package fr.velo.qualite

import android.annotation.SuppressLint
import android.app.*
import android.content.Intent
import android.hardware.*
import android.location.*
import android.os.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.util.UUID
import kotlin.math.*

private const val LONGUEUR = 20.0
private const val ROGNAGE = 5 // tronçons supprimés au début et à la fin (vie privée)

class MesureService : Service(), SensorEventListener, LocationListener {
    private val troncons = mutableListOf<JSONObject>()
    private val tampon = ArrayDeque<Pair<Long, Double>>()
    private val gravite = FloatArray(3)
    private var prec: Location? = null
    private var debut: Location? = null
    private var dist = 0.0
    private var somme = 0.0
    private var pic = 0.0
    private var n = 0
    private var tDebut = 0L
    private lateinit var verrou: PowerManager.WakeLock

    override fun onBind(i: Intent?): IBinder? = null

    @SuppressLint("MissingPermission", "WakelockTimeout")
    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("m", "Mesure", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, Notification.Builder(this, "m").setContentTitle("Mesure de la piste en cours")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation).build())
        verrou = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "velo:mesure")
        verrou.acquire()
        val sm = getSystemService(SensorManager::class.java)
        for (type in listOf(Sensor.TYPE_GRAVITY, Sensor.TYPE_LINEAR_ACCELERATION))
            sm.getDefaultSensor(type)?.let { sm.registerListener(this, it, 10000) }
        getSystemService(LocationManager::class.java).requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this)
    }

    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type == Sensor.TYPE_GRAVITY) { e.values.copyInto(gravite, 0, 0, 3); return }
        val g = sqrt(gravite.sumOf { (it * it).toDouble() })
        if (g < 1) return
        // projection sur la verticale : indépendant de l'orientation du téléphone
        val v = (0..2).sumOf { (e.values[it] * gravite[it]).toDouble() } / g
        tampon.addLast(e.timestamp to abs(v))
    }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    override fun onLocationChanged(loc: Location) {
        if (loc.accuracy > 15f) return
        val a = prec
        prec = loc
        val dt = if (a == null) 0L else loc.elapsedRealtimeNanos - a.elapsedRealtimeNanos
        // premier point, coupure GPS ou quasi-arrêt : on repart à zéro
        if (a == null || dt <= 0 || dt > 10_000_000_000L || loc.speed < 1.4f) {
            repartir(loc)
            return
        }
        val d = a.distanceTo(loc).toDouble()
        var parcouru = 0.0 // part de l'intervalle déjà attribuée
        while (d > 0 && dist + d * (1 - parcouru) >= LONGUEUR) {
            val f = parcouru + (LONGUEUR - dist) / d
            val t = a.elapsedRealtimeNanos + (f * dt).toLong()
            absorber(t)
            val fin = Location(loc).apply {
                latitude = a.latitude + f * (loc.latitude - a.latitude)
                longitude = a.longitude + f * (loc.longitude - a.longitude)
            }
            ajouter(debut!!, fin, t)
            debut = fin; tDebut = t; dist = 0.0; somme = 0.0; pic = 0.0; n = 0
            parcouru = f
        }
        dist += d * (1 - parcouru)
        absorber(loc.elapsedRealtimeNanos)
    }

    private fun repartir(l: Location) {
        debut = l; tDebut = l.elapsedRealtimeNanos; dist = 0.0; somme = 0.0; pic = 0.0; n = 0
        tampon.clear()
    }

    private fun absorber(t: Long) {
        while (tampon.isNotEmpty() && tampon.first().first <= t) {
            val v = tampon.removeFirst().second
            somme += v; pic = max(pic, v); n++
        }
    }

    private fun ajouter(a: Location, b: Location, t: Long) {
        if (n == 0 || t <= tDebut) return
        val p = getSharedPreferences("cfg", MODE_PRIVATE)
        val id = p.getString("id", null) ?: UUID.randomUUID().toString().also { p.edit().putString("id", it).apply() }
        val (x1, y1) = lambert93(a.latitude, a.longitude)
        val (x2, y2) = lambert93(b.latitude, b.longitude)
        val props = JSONObject().put("id_utilisateur", id).put("date", Instant.ofEpochMilli(b.time).toString())
            .put("x_debut", x1).put("y_debut", y1).put("x_fin", x2).put("y_fin", y2)
            .put("vitesse_kmh", LONGUEUR / ((t - tDebut) / 1e9) * 3.6)
            .put("acc_moy", somme / n).put("acc_pic", pic).put("nb_mesures", n)
        val coords = JSONArray().put(JSONArray().put(a.longitude).put(a.latitude))
            .put(JSONArray().put(b.longitude).put(b.latitude))
        troncons.add(JSONObject().put("type", "Feature").put("properties", props)
            .put("geometry", JSONObject().put("type", "LineString").put("coordinates", coords)))
    }

    /** WGS84 vers Lambert 93 (EPSG:2154), France métropolitaine. */
    private fun lambert93(lat: Double, lon: Double): Pair<Double, Double> {
        val e = 0.0818191910428
        val n = 0.7256077650
        val s = sin(Math.toRadians(lat))
        val iso = atanh(s) - e * atanh(e * s)
        val r = 11754255.426 * exp(-n * iso)
        val g = n * Math.toRadians(lon - 3.0)
        return Pair(700000.0 + r * sin(g), 12655612.050 - r * cos(g))
    }

    override fun onDestroy() {
        getSystemService(SensorManager::class.java).unregisterListener(this)
        getSystemService(LocationManager::class.java).removeUpdates(this)
        val utiles = troncons.drop(ROGNAGE).dropLast(ROGNAGE)
        if (utiles.isNotEmpty()) {
            File(filesDir, "trajet_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.geojson")
                .writeText(JSONObject().put("type", "FeatureCollection").put("features", JSONArray(utiles)).toString())
        }
        envoyer(applicationContext)
        verrou.release()
        super.onDestroy()
    }
}

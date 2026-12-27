package fr.velo.qualite

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.widget.Toast
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** Envoie les trajets en attente ; les échecs restent sur le téléphone. */
fun envoyer(c: Context) = thread {
    val p = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)
    var ok = 0
    var echec = 0
    c.filesDir.listFiles { f -> f.name.endsWith(".geojson") }?.forEach { f ->
        try {
            val h = URL("https://api.github.com/repos/${p.getString("depot", "")}/contents/docs/data/${f.name}")
                .openConnection() as HttpURLConnection
            h.requestMethod = "PUT"
            h.doOutput = true
            h.setRequestProperty("Authorization", "Bearer ${p.getString("jeton", "")}")
            h.setRequestProperty("Accept", "application/vnd.github+json")
            val corps = JSONObject().put("message", "Ajout ${f.name}")
                .put("content", Base64.encodeToString(f.readBytes(), Base64.NO_WRAP))
            h.outputStream.use { it.write(corps.toString().toByteArray()) }
            if (h.responseCode == 201) { f.delete(); ok++ } else echec++
        } catch (e: Exception) { echec++ }
    }
    Handler(Looper.getMainLooper()).post {
        Toast.makeText(c, "Trajets envoyés : $ok, en attente : $echec", Toast.LENGTH_LONG).show()
    }
}

package fr.velo.qualite

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowInsets
import android.widget.*

class MainActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = getSharedPreferences("cfg", MODE_PRIVATE)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
        fun champ(cle: String, aide: String, secret: Boolean = false) = EditText(this).apply {
            hint = aide; setText(p.getString(cle, ""))
            if (secret) inputType = 0x81
            box.addView(this)
        }
        val depot = champ("depot", "Dépôt GitHub (compte/depot)")
        val jeton = champ("jeton", "Jeton GitHub", true)
        fun bouton(t: String, action: () -> Unit) = box.addView(Button(this).apply { text = t; setOnClickListener { action() } })
        bouton("Démarrer") {
            p.edit().putString("depot", depot.text.toString().trim()).putString("jeton", jeton.text.toString().trim()).apply()
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                startForegroundService(Intent(this, MesureService::class.java))
                Toast.makeText(this, "Mesure en cours", Toast.LENGTH_SHORT).show()
            } else {
                val perms = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
                requestPermissions(perms.toTypedArray(), 1)
            }
        }
        bouton("Arrêter et envoyer") { stopService(Intent(this, MesureService::class.java)) }
        box.setOnApplyWindowInsetsListener { v, i ->
            if (Build.VERSION.SDK_INT >= 30) {
                val s = i.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(32, s.top + 100, 32, s.bottom)
            }
            i
        }
        setContentView(box)
    }
}

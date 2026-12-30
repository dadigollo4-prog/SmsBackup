package com.example.smsbackup

import android.Manifest
import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.*
import androidx.work.*

private const val BG = "#0A0A12"
private const val NEON_GREEN = "#39FF14"
private const val NEON_CYAN = "#00F6FF"
private const val NEON_PINK = "#FF2FD0"
private const val FIELD_BG = "#14141F"

class MainActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val p = prefs(this)

        val root = ScrollView(this).apply { setBackgroundColor(Color.parseColor(BG)) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(56, 120, 56, 56)
        }
        root.addView(box)

        fun title(text: String, color: String) = TextView(this).apply {
            this.text = text
            setTextColor(Color.parseColor(color))
            textSize = 24f
            setPadding(0, 0, 0, 40)
            gravity = Gravity.CENTER
        }

        fun neonField(hintText: String, accent: String, password: Boolean = false, phone: Boolean = false) =
            EditText(this).apply {
                hint = hintText
                setHintTextColor(Color.parseColor("#6B6B80"))
                setTextColor(Color.parseColor(accent))
                setBackgroundColor(Color.TRANSPARENT)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor(FIELD_BG))
                    cornerRadius = 20f
                    setStroke(3, Color.parseColor(accent))
                }
                setPadding(32, 28, 32, 28)
                inputType = when {
                    password -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                    phone -> InputType.TYPE_CLASS_PHONE
                    else -> InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS or InputType.TYPE_CLASS_TEXT
                }
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.setMargins(0, 0, 0, 36)
                layoutParams = lp
            }

        fun neonButton(text: String, accent: String) = Button(this).apply {
            this.text = text
            setTextColor(Color.parseColor(BG))
            isAllCaps = false
            setBackgroundColor(Color.TRANSPARENT)
            background = GradientDrawable().apply {
                setColor(Color.parseColor(accent))
                cornerRadius = 24f
            }
            setPadding(32, 28, 32, 28)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.setMargins(0, 16, 0, 16)
            layoutParams = lp
        }

        box.addView(title("⚡ HIFADHI SMS ⚡", NEON_CYAN))

        val email = neonField("Gmail yako (ya kutuma)", NEON_GREEN).apply { setText(p.getString("email", "")) }
        val pass = neonField("App Password (herufi 16)", NEON_PINK, password = true)
        val recvEmail = neonField("Email ya kupokea nakala (hiari)", NEON_CYAN).apply { setText(p.getString("recvEmail", "")) }
        val filterNumber = neonField("Namba ya kuchuja (hiari)", NEON_GREEN, phone = true).apply { setText(p.getString("filterNumber", "")) }
        val start = neonButton("ANZA KUHIFADHI", NEON_GREEN)
        val stop = neonButton("SIMAMISHA", NEON_PINK)

        listOf(email, pass, recvEmail, filterNumber, start, stop).forEach { box.addView(it) }
        setContentView(root)

        val perms = mutableListOf(Manifest.permission.READ_SMS, Manifest.permission.READ_CALL_LOG)
        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        requestPermissions(perms.toTypedArray(), 1)

        start.setOnClickListener {
            val e = email.text.toString().trim()
            val pw = pass.text.toString().replace(" ", "")
            if (e.isEmpty() || pw.isEmpty()) {
                toast("Jaza email na App Password")
                return@setOnClickListener
            }
            val re = recvEmail.text.toString().trim()
            val fn = filterNumber.text.toString().trim()
            p.edit().putString("email", e).putString("pass", pw)
                .putString("recvEmail", re).putString("filterNumber", fn).apply()
            schedule(this, 0, ExistingWorkPolicy.REPLACE)
            toast("Imeanza")
        }
        stop.setOnClickListener {
            WorkManager.getInstance(this).cancelUniqueWork("backup")
            p.edit().remove("pass").apply()
            toast("Imesimamishwa")
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}

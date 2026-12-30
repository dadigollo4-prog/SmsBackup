package com.example.smsbackup

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.provider.CallLog
import androidx.work.*
import java.util.concurrent.TimeUnit
import androidx.work.WorkerParameters
import java.text.SimpleDateFormat
import java.util.*
import javax.mail.*
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeMessage

class BackupWorker(c: Context, w: WorkerParameters) : Worker(c, w) {
    override fun doWork(): Result {
        val result = backup()
        // Panga awamu inayofuata baada ya dakika 2
        if (result == Result.success() && !isStopped) {
            schedule(applicationContext, 2, ExistingWorkPolicy.APPEND_OR_REPLACE)
        }
        return result
    }

    private fun backup(): Result {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        // Hakuna kuhifadhi kwa siri: arifa zikizimwa, app haitumi kitu
        if (!nm.areNotificationsEnabled()) return Result.success()
        return try {
            val p = prefs(applicationContext)
            val email = p.getString("email", null) ?: return Result.success()
            val pass = p.getString("pass", null) ?: return Result.success()
            val recv = p.getString("recvEmail", "")?.ifBlank { email } ?: email
            val filter = p.getString("filterNumber", "")?.filter { it.isDigit() } ?: ""
            val filterLast = if (filter.length >= 7) filter.takeLast(9) else null
            var total = 0
            while (!isStopped) {
                val (text, lastId, count) = readBatch(p.getLong("lastId", 0), filterLast)
                if (count > 0) {
                    send(email, pass, recv, text, "Nakala ya SMS ($count)")
                    total += count
                }
                if (lastId == p.getLong("lastId", 0)) break
                p.edit().putLong("lastId", lastId).apply()
            }
            var calls = 0
            while (!isStopped) {
                val (text, lastId, count) = readCalls(p.getLong("lastCallId", 0), filterLast)
                if (count == 0) break
                send(email, pass, recv, text, "Nakala ya simu ($count)")
                p.edit().putLong("lastCallId", lastId).apply()
                calls += count
            }
            if (total + calls > 0) notify(nm, "SMS $total na simu $calls zimetumwa kwa $recv")
            Result.success()
        } catch (e: AuthenticationFailedException) {
            notify(nm, "Email au App Password si sahihi")
            Result.failure()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    private fun numberMatches(num: String?, filterLast: String?): Boolean {
        if (filterLast == null) return true
        val digits = num?.filter { it.isDigit() } ?: return false
        return digits.length >= 7 && digits.takeLast(9) == filterLast
    }

    private fun readBatch(after: Long, filterLast: String? = null): Triple<String, Long, Int> {
        val out = StringBuilder()
        var last = after
        var n = 0
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        applicationContext.contentResolver.query(
            Uri.parse("content://sms"),
            arrayOf("_id", "address", "date", "type", "body"),
            "_id > ?", arrayOf(after.toString()), "_id ASC"
        )?.use { c ->
            while (n < 200 && c.moveToNext()) {
                val type = c.getInt(3)
                if (type == 4 || type == 6) break // bado inatumwa; jaribu baadaye
                last = c.getLong(0)
                if (type != 1 && type != 2) continue
                if (!numberMatches(c.getString(1), filterLast)) continue
                val dir = if (type == 1) "IMEINGIA kutoka" else "IMETOKA kwenda"
                out.append("${fmt.format(Date(c.getLong(2)))} | $dir ${c.getString(1)}\n")
                out.append("${c.getString(4)}\n\n")
                n++
            }
        }
        return Triple(out.toString(), last, n)
    }

    private fun readCalls(after: Long, filterLast: String? = null): Triple<String, Long, Int> {
        val out = StringBuilder()
        var last = after
        var n = 0
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        applicationContext.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf("_id", "number", "date", "type", "duration"),
            "_id > ?", arrayOf(after.toString()), "_id ASC"
        )?.use { c ->
            while (n < 200 && c.moveToNext()) {
                last = c.getLong(0)
                val type = c.getInt(3)
                // Ukiwa umeweka namba ya kuchuja, tuma tu "hukupokea" (missed) za namba hiyo
                if (filterLast != null && type != CallLog.Calls.MISSED_TYPE) continue
                if (!numberMatches(c.getString(1), filterLast)) continue
                val kind = when (type) {
                    CallLog.Calls.INCOMING_TYPE -> "ULIPIGIWA na"
                    CallLog.Calls.OUTGOING_TYPE -> "ULIPIGA kwa"
                    CallLog.Calls.MISSED_TYPE -> "HUKUPOKEA ya"
                    CallLog.Calls.REJECTED_TYPE -> "ULIKATAA ya"
                    else -> "NYINGINE"
                }
                val sec = c.getLong(4)
                out.append("${fmt.format(Date(c.getLong(2)))} | $kind ${c.getString(1)}")
                out.append(" | dk ${sec / 60} sek ${sec % 60}\n")
                n++
            }
        }
        return Triple(out.toString(), last, n)
    }

    private fun send(email: String, pass: String, recv: String, body: String, subject: String) {
        val props = Properties().apply {
            put("mail.smtp.host", "smtp.gmail.com")
            put("mail.smtp.port", "465")
            put("mail.smtp.auth", "true")
            put("mail.smtp.ssl.enable", "true")
            put("mail.smtp.ssl.checkserveridentity", "true")
            put("mail.smtp.connectiontimeout", "20000")
            put("mail.smtp.timeout", "20000")
        }
        val session = Session.getInstance(props, object : Authenticator() {
            override fun getPasswordAuthentication() = PasswordAuthentication(email, pass)
        })
        val msg = MimeMessage(session)
        msg.setFrom(InternetAddress(email))
        msg.setRecipient(Message.RecipientType.TO, InternetAddress(recv))
        msg.setSubject(subject, "UTF-8")
        msg.setText(body, "UTF-8")
        Transport.send(msg)
    }

    private fun notify(nm: NotificationManager, text: String) {
        nm.createNotificationChannel(
            NotificationChannel("backup", "Hifadhi SMS", NotificationManager.IMPORTANCE_DEFAULT)
        )
        nm.notify(1, Notification.Builder(applicationContext, "backup")
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("Hifadhi SMS")
            .setContentText(text)
            .build())
    }
}

fun schedule(c: Context, minutes: Long, policy: ExistingWorkPolicy) {
    val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    WorkManager.getInstance(c).enqueueUniqueWork(
        "backup", policy,
        OneTimeWorkRequestBuilder<BackupWorker>()
            .setInitialDelay(minutes, TimeUnit.MINUTES)
            .setConstraints(net).build()
    )
}

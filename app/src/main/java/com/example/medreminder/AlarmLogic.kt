package com.example.medreminder

import android.app.*
import android.content.*
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.*

data class Medicine(
    val id: Int,
    val name: String,
    val hour: Int,
    val minute: Int,
    var remainingDoses: Int
)

object MedStorage {
    private const val PREFS = "med_prefs"
    private const val KEY_LIST = "med_list"

    fun getList(context: Context): MutableList<Medicine> {
        val json = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LIST, null)
            ?: return mutableListOf()
        val type = object : TypeToken<MutableList<Medicine>>() {}.type
        return Gson().fromJson(json, type)
    }

    fun saveList(context: Context, list: List<Medicine>) {
        val json = Gson().toJson(list)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LIST, json).apply()
    }

    fun scheduleAlarm(context: Context, med: Medicine, delayMillis: Long? = null) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra("MED_ID", med.id)
            putExtra("MED_NAME", med.name)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context, med.id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val triggerTime = if (delayMillis != null) {
            System.currentTimeMillis() + delayMillis
        } else {
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, med.hour)
                set(Calendar.MINUTE, med.minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
            }
            cal.timeInMillis
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
        } else {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
        }
    }

    fun cancelAlarm(context: Context, medId: Int) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            context, medId, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val medId = intent.getIntExtra("MED_ID", -1)
        val medName = intent.getStringExtra("MED_NAME") ?: "Лекарство"

        val fullScreenIntent = Intent(context, AlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("MED_ID", medId)
            putExtra("MED_NAME", medName)
        }
        val fullScreenPendingIntent = PendingIntent.getActivity(
            context, medId, fullScreenIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val channelId = "med_alarm_channel"
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Приём лекарств", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
            }
            nm.createNotificationChannel(channel)
        }

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Пора принять лекарство!")
            .setContentText(medName)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .setAutoCancel(true)
            .build()

        nm.notify(medId, notification)

        try {
            context.startActivity(fullScreenIntent)
        } catch (_: Exception) {}
    }
}

class AlarmActivity : AppCompatActivity() {
    private var ringtone: Ringtone? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                        WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                        WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }

        val medId = intent.getIntExtra("MED_ID", -1)
        val medName = intent.getStringExtra("MED_NAME") ?: "Лекарство"

        val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        ringtone = RingtoneManager.getRingtone(applicationContext, alarmUri)
        ringtone?.play()

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }

        val title = TextView(this).apply {
            text = "ВРЕМЯ ПРИНЯТЬ:\n$medName"
            textSize = 26f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 64)
        }

        val btnTaken = Button(this).apply {
            text = "ВЫПИЛ"
            textSize = 20f
            setOnClickListener {
                stopSoundAndNotification(medId)
                handleTaken(medId)
            }
        }

        val btnSnooze = Button(this).apply {
            text = "Напомнить через 2 часа"
            textSize = 18f
            setOnClickListener {
                stopSoundAndNotification(medId)
                val list = MedStorage.getList(this@AlarmActivity)
                val med = list.find { it.id == medId }
                if (med != null) {
                    MedStorage.scheduleAlarm(this@AlarmActivity, med, 2 * 60 * 60 * 1000L)
                    Toast.makeText(this@AlarmActivity, "Напомним через 2 часа", Toast.LENGTH_LONG).show()
                }
                finish()
            }
        }

        layout.addView(title)
        layout.addView(btnTaken)
        layout.addView(btnSnooze)
        setContentView(layout)
    }

    private fun handleTaken(medId: Int) {
        val list = MedStorage.getList(this)
        val med = list.find { it.id == medId }
        if (med != null) {
            med.remainingDoses -= 1
            if (med.remainingDoses <= 0) {
                list.remove(med)
                MedStorage.saveList(this, list)
                showCourseCompletedNotification(med.name)
                AlertDialog.Builder(this)
                    .setTitle("Курс завершён!")
                    .setMessage("Лекарство «${med.name}» полностью выпито.")
                    .setPositiveButton("ОК") { _, _ -> finish() }
                    .setCancelable(false)
                    .show()
                return
            } else {
                MedStorage.saveList(this, list)
                MedStorage.scheduleAlarm(this, med)
            }
        }
        finish()
    }

    private fun showCourseCompletedNotification(medName: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notification = NotificationCompat.Builder(this, "med_alarm_channel")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Курс завершён")
            .setContentText("Лекарство «$medName» полностью выпито!")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        nm.notify((System.currentTimeMillis() % 10000).toInt(), notification)
    }

    private fun stopSoundAndNotification(medId: Int) {
        ringtone?.stop()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(medId)
    }

    override fun onDestroy() {
        ringtone?.stop()
        super.onDestroy()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val list = MedStorage.getList(context)
            for (med in list) {
                if (med.remainingDoses > 0) {
                    MedStorage.scheduleAlarm(context, med)
                }
            }
        }
    }
}

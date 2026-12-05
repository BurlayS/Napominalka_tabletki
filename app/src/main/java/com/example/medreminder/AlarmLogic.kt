package com.example.medreminder

import android.app.*
import android.content.*
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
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

data class TimeSlot(val hour: Int, val minute: Int)

data class Medicine(
    val id: Int,
    val name: String,
    val dosage: String,
    val mode: Int,
    val times: List<TimeSlot>,
    val intervalHours: Int = 8,
    val daysOfWeek: List<Int> = emptyList(),
    var remainingDoses: Int
)

data class SugarRecord(
    val id: Long,
    val date: String,
    val time: String,
    val value: Float,
    val note: String
)

object MedStorage {
    private const val PREFS = "med_prefs_v2"
    private const val KEY_LIST = "med_list_v2"
    private const val KEY_SUGAR = "sugar_list_v1"

    fun getList(context: Context): MutableList<Medicine> {
        val json = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LIST, null)
            ?: return mutableListOf()
        return Gson().fromJson(json, object : TypeToken<MutableList<Medicine>>() {}.type)
    }

    fun saveList(context: Context, list: List<Medicine>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LIST, Gson().toJson(list)).apply()
    }

    fun getSugarList(context: Context): MutableList<SugarRecord> {
        val json = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_SUGAR, null)
            ?: return mutableListOf()
        return Gson().fromJson(json, object : TypeToken<MutableList<SugarRecord>>() {}.type)
    }

    fun saveSugarList(context: Context, list: List<SugarRecord>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_SUGAR, Gson().toJson(list)).apply()
    }

    fun scheduleAllForMed(context: Context, med: Medicine, snoozeMillis: Long? = null) {
        cancelAllForMed(context, med.id)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        if (snoozeMillis != null) {
            setSingleAlarm(context, alarmManager, med, 0, System.currentTimeMillis() + snoozeMillis)
            return
        }

        when (med.mode) {
            0 -> {
                med.times.forEachIndexed { index, slot ->
                    val cal = Calendar.getInstance().apply {
                        set(Calendar.HOUR_OF_DAY, slot.hour)
                        set(Calendar.MINUTE, slot.minute)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                        if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
                    }
                    setSingleAlarm(context, alarmManager, med, index, cal.timeInMillis)
                }
            }
            1 -> {
                val first = med.times.firstOrNull() ?: TimeSlot(9, 0)
                val cal = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, first.hour)
                    set(Calendar.MINUTE, first.minute)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                    while (timeInMillis <= System.currentTimeMillis()) {
                        add(Calendar.HOUR_OF_DAY, med.intervalHours)
                    }
                }
                setSingleAlarm(context, alarmManager, med, 0, cal.timeInMillis)
            }
            2 -> {
                val slot = med.times.firstOrNull() ?: TimeSlot(9, 0)
                val cal = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, slot.hour)
                    set(Calendar.MINUTE, slot.minute)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                    if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
                    if (med.daysOfWeek.isNotEmpty()) {
                        var safety = 0
                        while (!med.daysOfWeek.contains(get(Calendar.DAY_OF_WEEK)) && safety < 8) {
                            add(Calendar.DAY_OF_YEAR, 1)
                            safety++
                        }
                    }
                }
                setSingleAlarm(context, alarmManager, med, 0, cal.timeInMillis)
            }
        }
    }

    private fun setSingleAlarm(context: Context, am: AlarmManager, med: Medicine, slotIdx: Int, triggerAt: Long) {
        val reqCode = med.id * 10 + slotIdx
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra("MED_ID", med.id)
            putExtra("MED_NAME", med.name)
            putExtra("MED_DOSAGE", med.dosage)
        }
        val pi = PendingIntent.getBroadcast(context, reqCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        } else {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
    }

    fun cancelAllForMed(context: Context, medId: Int) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        for (i in 0..5) {
            val pi = PendingIntent.getBroadcast(
                context, medId * 10 + i, Intent(context, AlarmReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.cancel(pi)
        }
    }
}
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val medId = intent.getIntExtra("MED_ID", -1)
        val medName = intent.getStringExtra("MED_NAME") ?: "Лекарство"
        val medDosage = intent.getStringExtra("MED_DOSAGE") ?: ""

        val fullScreenIntent = Intent(context, AlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("MED_ID", medId)
            putExtra("MED_NAME", medName)
            putExtra("MED_DOSAGE", medDosage)
        }
        val pi = PendingIntent.getActivity(context, medId, fullScreenIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val channelId = "med_alarm_sea"
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(NotificationChannel(channelId, "Приём лекарств", NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true) })
        }

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Пора принять: $medName")
            .setContentText(if (medDosage.isNotEmpty()) "Дозировка: $medDosage" else "Время приёма по расписанию")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setFullScreenIntent(pi, true)
            .setAutoCancel(true)
            .build()

        nm.notify(medId, notification)
        try { context.startActivity(fullScreenIntent) } catch (_: Exception) {}
    }
}

class AlarmActivity : AppCompatActivity() {
    private var ringtone: Ringtone? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true); setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        val medId = intent.getIntExtra("MED_ID", -1)
        val medName = intent.getStringExtra("MED_NAME") ?: "Лекарство"
        val medDosage = intent.getStringExtra("MED_DOSAGE") ?: ""

        val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        ringtone = RingtoneManager.getRingtone(applicationContext, alarmUri)
        ringtone?.play()

        val seaBg = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#0277BD"), Color.parseColor("#00897B"), Color.parseColor("#26A69A"))
        )

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = seaBg
            setPadding(48, 48, 48, 48)
        }

        val title = TextView(this).apply {
            text = "🌊 ВРЕМЯ ПРИНЯТЬ:\n\n$medName\n${if (medDosage.isNotEmpty()) "($medDosage)" else ""}"
            textSize = 26f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 64)
        }

        val btnTaken = Button(this).apply {
            text = "✅ ВЫПИЛ"
            textSize = 20f
            setBackgroundColor(Color.parseColor("#E0F2F1"))
            setTextColor(Color.parseColor("#004D40"))
            setPadding(48, 24, 48, 24)
            setOnClickListener {
                stopSound(medId)
                handleTaken(medId)
            }
        }

        val btnSnooze = Button(this).apply {
            text = "⏳ Напомнить через 2 часа"
            textSize = 18f
            setBackgroundColor(Color.parseColor("#B3E5FC"))
            setTextColor(Color.parseColor("#01579B"))
            setPadding(36, 20, 36, 20)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = 32 }
            setOnClickListener {
                stopSound(medId)
                val med = MedStorage.getList(this@AlarmActivity).find { it.id == medId }
                if (med != null) {
                    MedStorage.scheduleAllForMed(this@AlarmActivity, med, 2 * 60 * 60 * 1000L)
                    Toast.makeText(this@AlarmActivity, "Напомним через 2 часа", Toast.LENGTH_LONG).show()
                }
                finish()
            }
        }

        layout.addView(title); layout.addView(btnTaken); layout.addView(btnSnooze)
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
                MedStorage.cancelAllForMed(this, med.id)
                AlertDialog.Builder(this)
                    .setTitle("🌿 Курс завершён!")
                    .setMessage("Лекарство «${med.name}» полностью выпито.")
                    .setPositiveButton("Отлично") { _, _ -> finish() }
                    .setCancelable(false)
                    .show()
                return
            } else {
                MedStorage.saveList(this, list)
                if (med.mode == 1) {
                    MedStorage.scheduleAllForMed(this, med, med.intervalHours * 60 * 60 * 1000L)
                } else {
                    MedStorage.scheduleAllForMed(this, med)
                }
            }
        }
        finish()
    }

    private fun stopSound(medId: Int) {
        ringtone?.stop()
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(medId)
    }

    override fun onDestroy() { ringtone?.stop(); super.onDestroy() }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            MedStorage.getList(context).filter { it.remainingDoses > 0 }.forEach { MedStorage.scheduleAllForMed(context, it) }
        }
    }
}

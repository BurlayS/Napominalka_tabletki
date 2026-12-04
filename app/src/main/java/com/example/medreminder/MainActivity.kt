package com.example.medreminder

import android.Manifest
import android.app.AlarmManager
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat

class MainActivity : AppCompatActivity() {
    private lateinit var listContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestPermissionsIfNeeded()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val btnAdd = Button(this).apply {
            text = "+ Добавить лекарство"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { showAddDialog() }
        }

        val btnClear = Button(this).apply {
            text = "Очистить всё"
            setOnClickListener {
                MedStorage.getList(this@MainActivity).forEach { MedStorage.cancelAlarm(this@MainActivity, it.id) }
                MedStorage.saveList(this@MainActivity, emptyList())
                refreshList()
            }
        }

        header.addView(btnAdd)
        header.addView(btnClear)
        root.addView(header)

        val scroll = ScrollView(this)
        listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 24, 0, 0)
        }
        scroll.addView(listContainer)
        root.addView(scroll)

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        refreshList()
    }

    private fun refreshList() {
        listContainer.removeAllViews()
        val list = MedStorage.getList(this)
        if (list.isEmpty()) {
            listContainer.addView(TextView(this).apply {
                text = "Список пуст. Нажмите «+ Добавить лекарство»."
                textSize = 16f
                setPadding(0, 32, 0, 0)
            })
            return
        }

        for (med in list) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(16, 24, 16, 24)
            }

            val timeStr = String.format("%02d:%02d", med.hour, med.minute)
            val info = TextView(this).apply {
                text = "${med.name}\nВремя: $timeStr | Осталось приёмов: ${med.remainingDoses}"
                textSize = 16f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val btnDel = Button(this).apply {
                text = "Удалить"
                setOnClickListener {
                    MedStorage.cancelAlarm(this@MainActivity, med.id)
                    val updated = MedStorage.getList(this@MainActivity).filter { it.id != med.id }
                    MedStorage.saveList(this@MainActivity, updated)
                    refreshList()
                }
            }

            row.addView(info)
            row.addView(btnDel)
            listContainer.addView(row)
        }
    }

    private fun showAddDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 24)
        }

        val etName = EditText(this).apply { hint = "Название лекарства (напр. Нурофен)" }
        val timePicker = TimePicker(this).apply { setIs24HourView(true) }

        val radioGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val rbDoses = RadioButton(this).apply { text = "Кол-во раз"; isChecked = true; id = 1 }
        val rbDays = RadioButton(this).apply { text = "Кол-во дней"; id = 2 }
        radioGroup.addView(rbDoses)
        radioGroup.addView(rbDays)

        val etCount = EditText(this).apply {
            hint = "Введите число (напр. 7)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }

        layout.addView(etName)
        layout.addView(timePicker)
        layout.addView(radioGroup)
        layout.addView(etCount)

        AlertDialog.Builder(this)
            .setTitle("Новое напоминание")
            .setView(layout)
            .setPositiveButton("Сохранить") { _, _ ->
                val name = etName.text.toString().trim()
                val count = etCount.text.toString().toIntOrNull() ?: 1
                if (name.isNotEmpty() && count > 0) {
                    val med = Medicine(
                        id = (System.currentTimeMillis() % Int.MAX_VALUE).toInt(),
                        name = name,
                        hour = timePicker.hour,
                        minute = timePicker.minute,
                        remainingDoses = count
                    )
                    val list = MedStorage.getList(this)
                    list.add(med)
                    MedStorage.saveList(this, list)
                    MedStorage.scheduleAlarm(this, med)
                    refreshList()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun requestPermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (!alarmManager.canScheduleExactAlarms()) {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
            }
        }
    }
}

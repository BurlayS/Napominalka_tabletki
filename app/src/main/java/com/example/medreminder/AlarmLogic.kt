package com.example.medreminder

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : AppCompatActivity() {
    private lateinit var listContainer: LinearLayout
    private var voiceCallback: ((String) -> Unit)? = null

    private val speechLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spokenText = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spokenText.isNullOrBlank()) {
                voiceCallback?.invoke(spokenText)
            }
        }
    }

    private fun startVoiceInput(prompt: String, onResult: (String) -> Unit) {
        voiceCallback = onResult
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
        }
        try {
            speechLauncher.launch(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "Голосовой ввод недоступен на устройстве", Toast.LENGTH_SHORT).show()
        }
    }

    private fun parseSugarFromSpeech(text: String): Float? {
        val cleaned = text.lowercase(Locale.getDefault())
            .replace(" и ", ".")
            .replace(" целых ", ".")
            .replace(",", ".")
        val match = Regex("""\d+(\.\d+)?""").find(cleaned)
        return match?.value?.toFloatOrNull()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestPermissionsIfNeeded()

        val natureBg = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                Color.parseColor("#B3E5FC"),
                Color.parseColor("#C8E6C9"),
                Color.parseColor("#B2DFDB")
            )
        )

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = natureBg
            setPadding(24, 36, 24, 24)
        }

        val appTitle = TextView(this).apply {
            text = "🌿 Здоровье и Лекарства 🌊"
            textSize = 21f
            setTextColor(Color.parseColor("#004D40"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 20)
        }
        root.addView(appTitle)

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val btnAdd = Button(this).apply {
            text = "+ Лекарство"
            textSize = 12f
            setBackgroundColor(Color.parseColor("#0288D1"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 6 }
            setOnClickListener { showAddDialog() }
        }

        val btnSugar = Button(this).apply {
            text = "🩸 Сахар"
            textSize = 12f
            setBackgroundColor(Color.parseColor("#00897B"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 6 }
            setOnClickListener { showAddSugarDialog() }
        }

        val btnVoiceSugar = Button(this).apply {
            text = "🎤 Сахар"
            textSize = 12f
            setBackgroundColor(Color.parseColor("#00695C"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 6 }
            setOnClickListener {
                startVoiceInput("Скажите уровень сахара, например: 5 и 6 после еды") { spoken ->
                    val valFloat = parseSugarFromSpeech(spoken)
                    if (valFloat != null && valFloat > 0f) {
                        val cal = Calendar.getInstance()
                        val dateStr = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(cal.time)
                        val timeStr = String.format("%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
                        val note = if (spoken.lowercase(Locale.getDefault()).contains("после")) "После еды" else "Натощак"

                        val list = MedStorage.getSugarList(this)
                        list.add(0, SugarRecord(System.currentTimeMillis(), dateStr, timeStr, valFloat, note))
                        MedStorage.saveSugarList(this, list)
                        refreshList()
                        Toast.makeText(this, "Записано: $valFloat ммоль/л ($note)", Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(this, "Не удалось распознать число: «$spoken»", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        val btnClear = Button(this).apply {
            text = "🗑️"
            textSize = 12f
            setBackgroundColor(Color.parseColor("#43A047"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Очистить данные?")
                    .setMessage("Удалить все лекарства и записи уровня сахара?")
                    .setPositiveButton("Да") { _, _ ->
                        MedStorage.getList(this@MainActivity).forEach { MedStorage.cancelAllForMed(this@MainActivity, it.id) }
                        MedStorage.saveList(this@MainActivity, emptyList())
                        MedStorage.saveSugarList(this@MainActivity, emptyList())
                        refreshList()
                    }
                    .setNegativeButton("Отмена", null)
                    .show()
            }
        }

        header.addView(btnAdd)
        header.addView(btnSugar)
        header.addView(btnVoiceSugar)
        header.addView(btnClear)
        root.addView(header)

        val scroll = ScrollView(this).apply { setPadding(0, 20, 0, 0) }
        listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(listContainer)
        root.addView(scroll)

        setContentView(root)
    }

    override fun onResume() { super.onResume(); refreshList() }
    private fun refreshList() {
        listContainer.removeAllViews()
        val list = MedStorage.getList(this)
        val sugarList = MedStorage.getSugarList(this)

        listContainer.addView(TextView(this).apply {
            text = "💊 График приёма лекарств"
            textSize = 17f
            setTextColor(Color.parseColor("#01579B"))
            setPadding(8, 8, 8, 12)
        })

        if (list.isEmpty()) {
            listContainer.addView(TextView(this).apply {
                text = "Нет активных лекарств. Нажмите «+ Лекарство»."
                textSize = 14f
                setTextColor(Color.parseColor("#00695C"))
                setPadding(16, 8, 16, 20)
            })
        } else {
            for (med in list) {
                val cardBg = GradientDrawable().apply {
                    setColor(Color.parseColor("#E6FFFFFF"))
                    cornerRadius = 26f
                    setStroke(3, Color.parseColor("#80CBC4"))
                }

                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = cardBg
                    setPadding(24, 20, 20, 20)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 16 }
                }

                val timesStr = med.times.joinToString(", ") { String.format("%02d:%02d", it.hour, it.minute) }
                val modeDesc = when (med.mode) {
                    0 -> "В день (${med.times.size} р.): $timesStr"
                    1 -> "Каждые ${med.intervalHours} ч. (старт $timesStr)"
                    else -> "По дням недели в $timesStr"
                }

                val info = TextView(this).apply {
                    text = "${med.name} ${if (med.dosage.isNotEmpty()) "(${med.dosage})" else ""}\n⏰ $modeDesc\n🍃 Осталось приёмов: ${med.remainingDoses}"
                    textSize = 15f
                    setTextColor(Color.parseColor("#1B5E20"))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }

                val btnDel = Button(this).apply {
                    text = "✕"
                    setBackgroundColor(Color.parseColor("#E0F7FA"))
                    setTextColor(Color.parseColor("#006064"))
                    setOnClickListener {
                        MedStorage.cancelAllForMed(this@MainActivity, med.id)
                        MedStorage.saveList(this@MainActivity, MedStorage.getList(this@MainActivity).filter { it.id != med.id })
                        refreshList()
                    }
                }

                card.addView(info); card.addView(btnDel)
                listContainer.addView(card)
            }
        }

        listContainer.addView(TextView(this).apply {
            text = "🩸 Дневник уровня сахара"
            textSize = 17f
            setTextColor(Color.parseColor("#004D40"))
            setPadding(8, 24, 8, 12)
        })

        if (sugarList.isEmpty()) {
            listContainer.addView(TextView(this).apply {
                text = "Записей пока нет. Нажмите «🩸 Сахар» или «🎤 Сахар»."
                textSize = 14f
                setTextColor(Color.parseColor("#00695C"))
                setPadding(16, 8, 16, 24)
            })
        } else {
            for (rec in sugarList) {
                val borderColor = when {
                    rec.value < 3.9f -> Color.parseColor("#0288D1")
                    rec.value > 7.8f -> Color.parseColor("#E65100")
                    else -> Color.parseColor("#43A047")
                }
                val cardBg = GradientDrawable().apply {
                    setColor(Color.parseColor("#F2FFFFFF"))
                    cornerRadius = 24f
                    setStroke(4, borderColor)
                }

                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = cardBg
                    setPadding(24, 18, 20, 18)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 14 }
                }

                val info = TextView(this).apply {
                    text = "📅 ${rec.date} в ${rec.time}  —  ${rec.value} ммоль/л\n${rec.note}"
                    textSize = 15f
                    setTextColor(Color.parseColor("#263238"))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }

                val btnDel = Button(this).apply {
                    text = "✕"
                    setBackgroundColor(Color.parseColor("#E0F2F1"))
                    setTextColor(Color.parseColor("#004D40"))
                    setOnClickListener {
                        MedStorage.saveSugarList(this@MainActivity, MedStorage.getSugarList(this@MainActivity).filter { it.id != rec.id })
                        refreshList()
                    }
                }

                card.addView(info); card.addView(btnDel)
                listContainer.addView(card)
            }
        }
    }

    private fun showAddSugarDialog() {
        val scroll = ScrollView(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 24, 36, 24)
            setBackgroundColor(Color.parseColor("#E0F2F1"))
        }
        scroll.addView(layout)

        val cal = Calendar.getInstance()
        val todayStr = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(cal.time)

        val tvDate = TextView(this).apply { text = "1. День (дата):"; textSize = 14f; setTextColor(Color.parseColor("#004D40")) }
        val etDate = EditText(this).apply { setText(todayStr) }

        val (timeBox, timeGetter, _) = createHorizontalTimePicker(
            "2. Время замера",
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE)
        )

        val tvVal = TextView(this).apply {
            text = "3. Уровень сахара (ммоль/л):"
            textSize = 14f
            setTextColor(Color.parseColor("#004D40"))
            setPadding(0, 20, 0, 4)
        }

        val valRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val etValue = EditText(this).apply {
            hint = "Например: 5.6"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val radioGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL; setPadding(0, 12, 0, 0) }
        val rbFasting = RadioButton(this).apply { text = "Натощак"; isChecked = true; id = 1 }
        val rbAfterMeal = RadioButton(this).apply { text = "После еды"; id = 2 }
        radioGroup.addView(rbFasting)
        radioGroup.addView(rbAfterMeal)

        val btnMicVal = Button(this).apply {
            text = "🎤"
            setBackgroundColor(Color.parseColor("#00897B"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                startVoiceInput("Назовите показатель сахара") { spoken ->
                    val parsed = parseSugarFromSpeech(spoken)
                    if (parsed != null) {
                        etValue.setText(parsed.toString())
                        if (spoken.lowercase(Locale.getDefault()).contains("после")) {
                            rbAfterMeal.isChecked = true
                        }
                    } else {
                        Toast.makeText(this@MainActivity, "Распознано: $spoken", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        valRow.addView(etValue)
        valRow.addView(btnMicVal)

        layout.addView(tvDate)
        layout.addView(etDate)
        layout.addView(timeBox)
        layout.addView(tvVal)
        layout.addView(valRow)
        layout.addView(radioGroup)

        AlertDialog.Builder(this)
            .setTitle("🩸 Запись уровня сахара")
            .setView(scroll)
            .setPositiveButton("Сохранить") { _, _ ->
                val dateText = etDate.text.toString().trim().ifEmpty { todayStr }
                val rawVal = etValue.text.toString().replace(",", ".").toFloatOrNull()
                val slot = timeGetter()
                val timeText = String.format("%02d:%02d", slot.hour, slot.minute)
                val noteText = if (rbFasting.isChecked) "Натощак" else "После еды"

                if (rawVal != null && rawVal > 0f) {
                    val list = MedStorage.getSugarList(this)
                    list.add(0, SugarRecord(System.currentTimeMillis(), dateText, timeText, rawVal, noteText))
                    MedStorage.saveSugarList(this, list)
                    refreshList()
                } else {
                    Toast.makeText(this, "Введите корректное значение сахара", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
    private fun createHorizontalTimePicker(label: String, defaultHour: Int, defaultMin: Int): Triple<LinearLayout, () -> TimeSlot, Unit> {
        var curH = defaultHour
        var curM = defaultMin

        val boxBg = GradientDrawable().apply {
            setColor(Color.parseColor("#F1F8E9"))
            cornerRadius = 20f
            setStroke(2, Color.parseColor("#81C784"))
        }

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = boxBg
            setPadding(24, 16, 24, 16)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = 16 }
        }

        val tvTime = TextView(this).apply {
            text = "$label: ${String.format("%02d:%02d", curH, curM)}"
            textSize = 17f
            setTextColor(Color.parseColor("#01579B"))
        }

        val tvHLabel = TextView(this).apply { text = "Часы (0–23):"; textSize = 12f; setTextColor(Color.DKGRAY) }
        val seekH = SeekBar(this).apply {
            max = 23
            progress = curH
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    curH = p
                    tvTime.text = "$label: ${String.format("%02d:%02d", curH, curM)}"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        val tvMLabel = TextView(this).apply { text = "Минуты (0–59):"; textSize = 12f; setTextColor(Color.DKGRAY) }
        val seekM = SeekBar(this).apply {
            max = 59
            progress = curM
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    curM = p
                    tvTime.text = "$label: ${String.format("%02d:%02d", curH, curM)}"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        box.addView(tvTime)
        box.addView(tvHLabel); box.addView(seekH)
        box.addView(tvMLabel); box.addView(seekM)

        return Triple(box, { TimeSlot(curH, curM) }, Unit)
    }

    private fun showAddDialog() {
        val scroll = ScrollView(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 24, 36, 24)
            setBackgroundColor(Color.parseColor("#E1F5FE"))
        }
        scroll.addView(layout)

        val nameRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val etName = EditText(this).apply {
            hint = "1. Название (напр. Магний)"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val btnMicName = Button(this).apply {
            text = "🎤"
            setBackgroundColor(Color.parseColor("#0288D1"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                startVoiceInput("Скажите название лекарства") { spoken ->
                    etName.setText(spoken.replaceFirstChar { it.uppercase() })
                }
            }
        }
        nameRow.addView(etName)
        nameRow.addView(btnMicName)

        val etDosage = EditText(this).apply { hint = "2. Дозировка (напр. 1 таб. или 5 мл)" }

        val tvModeTitle = TextView(this).apply {
            text = "3. Выберите вариант периодичности:"
            textSize = 15f
            setTextColor(Color.parseColor("#004D40"))
            setPadding(0, 16, 0, 8)
        }

        val spinnerMode = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("Ежедневно (несколько раз в день)", "Каждые N часов", "По выбранным дням недели")
            )
        }
        val detailsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val timeGetters = mutableListOf<() -> TimeSlot>()
        var etIntervalRef: EditText? = null
        val dayCheckBoxes = mutableMapOf<Int, CheckBox>()

        fun rebuildDetails(modeIndex: Int) {
            detailsContainer.removeAllViews()
            timeGetters.clear()
            dayCheckBoxes.clear()
            etIntervalRef = null

            when (modeIndex) {
                0 -> {
                    val tvFreq = TextView(this).apply { text = "Сколько раз в день принимать:"; setPadding(0, 12, 0, 4) }
                    val spinnerFreq = Spinner(this).apply {
                        adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("1 раз в день", "2 раза в день", "3 раза в день", "4 раза в день"))
                    }
                    val slidersBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

                    spinnerFreq.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                        override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                            slidersBox.removeAllViews()
                            timeGetters.clear()
                            val defaults = listOf(9, 14, 19, 22)
                            for (i in 0..pos) {
                                val (view, getter, _) = createHorizontalTimePicker("Приём №${i + 1}", defaults[i], 0)
                                slidersBox.addView(view)
                                timeGetters.add(getter)
                            }
                        }
                        override fun onNothingSelected(p: AdapterView<*>?) {}
                    }
                    detailsContainer.addView(tvFreq)
                    detailsContainer.addView(spinnerFreq)
                    detailsContainer.addView(slidersBox)
                }
                1 -> {
                    val etInt = EditText(this).apply {
                        hint = "Интервал в часах (например, 8)"
                        inputType = InputType.TYPE_CLASS_NUMBER
                        setText("8")
                    }
                    etIntervalRef = etInt
                    val (view, getter, _) = createHorizontalTimePicker("Время первого приёма", 9, 0)
                    timeGetters.add(getter)
                    detailsContainer.addView(etInt)
                    detailsContainer.addView(view)
                }
                2 -> {
                    val daysRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
                    val days = listOf(
                        "Пн" to Calendar.MONDAY, "Вт" to Calendar.TUESDAY, "Ср" to Calendar.WEDNESDAY,
                        "Чт" to Calendar.THURSDAY, "Пт" to Calendar.FRIDAY, "Сб" to Calendar.SATURDAY, "Вс" to Calendar.SUNDAY
                    )
                    for ((label, calDay) in days) {
                        val cb = CheckBox(this).apply { text = label; textSize = 11f }
                        dayCheckBoxes[calDay] = cb
                        daysRow.addView(cb)
                    }
                    val (view, getter, _) = createHorizontalTimePicker("Время приёма", 10, 0)
                    timeGetters.add(getter)
                    detailsContainer.addView(daysRow)
                    detailsContainer.addView(view)
                }
            }
        }

        spinnerMode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = rebuildDetails(pos)
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        val tvCourse = TextView(this).apply {
            text = "4. Длительность курса (сколько всего приёмов):"
            textSize = 15f
            setTextColor(Color.parseColor("#004D40"))
            setPadding(0, 20, 0, 4)
        }
        val etTotalDoses = EditText(this).apply {
            hint = "Всего раз выпить (напр. 14)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText("10")
        }

        layout.addView(nameRow)
        layout.addView(etDosage)
        layout.addView(tvModeTitle)
        layout.addView(spinnerMode)
        layout.addView(detailsContainer)
        layout.addView(tvCourse)
        layout.addView(etTotalDoses)

        AlertDialog.Builder(this)
            .setTitle("🌿 Новое лекарство")
            .setView(scroll)
            .setPositiveButton("Сохранить") { _, _ ->
                val name = etName.text.toString().trim()
                val dosage = etDosage.text.toString().trim()
                val total = etTotalDoses.text.toString().toIntOrNull() ?: 1
                val mode = spinnerMode.selectedItemPosition
                val times = timeGetters.map { it() }
                val interval = etIntervalRef?.text?.toString()?.toIntOrNull() ?: 8
                val selectedDays = dayCheckBoxes.filter { it.value.isChecked }.keys.toList()

                if (name.isNotEmpty() && total > 0 && times.isNotEmpty()) {
                    val med = Medicine(
                        id = (System.currentTimeMillis() % 100000).toInt(),
                        name = name,
                        dosage = dosage,
                        mode = mode,
                        times = times,
                        intervalHours = interval,
                        daysOfWeek = selectedDays,
                        remainingDoses = total
                    )
                    val list = MedStorage.getList(this)
                    list.add(med)
                    MedStorage.saveList(this, list)
                    MedStorage.scheduleAllForMed(this, med)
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
            val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (!am.canScheduleExactAlarms()) startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
        }
    }
}

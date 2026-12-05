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
import android.net.Uri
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
    private var reportStartStr = ""
    private var reportEndStr = ""

    private val speechLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) voiceCallback?.invoke(spoken)
        }
    }

    private val createPdfLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri: Uri? ->
        if (uri != null) {
            val ok = PdfReportGenerator.generateAndSave(
                this, uri, reportStartStr, reportEndStr,
                MedStorage.getSugarList(this), MedStorage.getList(this)
            )
            Toast.makeText(this, if (ok) "PDF-отчёт сохранён!" else "Ошибка сохранения PDF", Toast.LENGTH_LONG).show()
        }
    }

    private fun startVoiceInput(prompt: String, onResult: (String) -> Unit) {
        voiceCallback = onResult
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
        }
        try { speechLauncher.launch(intent) } catch (_: Exception) {
            Toast.makeText(this, "Голосовой ввод недоступен", Toast.LENGTH_SHORT).show()
        }
    }

    private fun parseSugarFromSpeech(text: String): Float? {
        val cleaned = text.lowercase(Locale.getDefault()).replace(" и ", ".").replace(" целых ", ".").replace(",", ".")
        return Regex("""\d+(\.\d+)?""").find(cleaned)?.value?.toFloatOrNull()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestPermissionsIfNeeded()

        val natureBg = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#B3E5FC"), Color.parseColor("#C8E6C9"), Color.parseColor("#B2DFDB"))
        )
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = natureBg; setPadding(24, 36, 24, 24)
        }
        root.addView(TextView(this).apply {
            text = "🌿 Здоровье и Лекарства 🌊"; textSize = 21f
            setTextColor(Color.parseColor("#004D40")); gravity = Gravity.CENTER; setPadding(0, 0, 0, 16)
        })

        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnAdd = Button(this).apply {
            text = "+ Лекарство"; textSize = 12f; setBackgroundColor(Color.parseColor("#0288D1")); setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 6 }
            setOnClickListener { showAddDialog() }
        }
        val btnSugar = Button(this).apply {
            text = "🩸 Сахар"; textSize = 12f; setBackgroundColor(Color.parseColor("#00897B")); setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 6 }
            setOnClickListener { showAddSugarDialog() }
        }
        val btnVoiceSugar = Button(this).apply {
            text = "🎤 Сахар"; textSize = 12f; setBackgroundColor(Color.parseColor("#00695C")); setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { handleQuickVoiceSugar() }
        }
        row1.addView(btnAdd); row1.addView(btnSugar); row1.addView(btnVoiceSugar)

        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 8, 0, 0) }
        val btnReport = Button(this).apply {
            text = "📄 PDF-отчёт"; textSize = 12f; setBackgroundColor(Color.parseColor("#0277BD")); setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 6 }
            setOnClickListener { showReportDialog() }
        }
        val btnClear = Button(this).apply {
            text = "🗑️ Очистить всё"; textSize = 12f; setBackgroundColor(Color.parseColor("#43A047")); setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { confirmClearAll() }
        }
        row2.addView(btnReport); row2.addView(btnClear)
        root.addView(row1); root.addView(row2)

        val scroll = ScrollView(this).apply { setPadding(0, 16, 0, 0) }
        listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(listContainer); root.addView(scroll)
        setContentView(root)
    }

    override fun onResume() { super.onResume(); refreshList() }

    private fun handleQuickVoiceSugar() {
        startVoiceInput("Скажите уровень сахара, например: 5 и 6 после еды") { spoken ->
            val valFloat = parseSugarFromSpeech(spoken)
            if (valFloat != null && valFloat > 0f) {
                val cal = Calendar.getInstance()
                val dateStr = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(cal.time)
                val timeStr = String.format("%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
                val note = if (spoken.lowercase(Locale.getDefault()).contains("после")) "После еды" else "Натощак"
                val list = MedStorage.getSugarList(this)
                list.add(0, SugarRecord(System.currentTimeMillis(), dateStr, timeStr, valFloat, note))
                MedStorage.saveSugarList(this, list); refreshList()
                Toast.makeText(this, "Записано: $valFloat ммоль/л ($note)", Toast.LENGTH_LONG).show()
            } else Toast.makeText(this, "Не распознано число: «$spoken»", Toast.LENGTH_LONG).show()
        }
    }

    private fun confirmClearAll() {
        AlertDialog.Builder(this).setTitle("Очистить данные?").setMessage("Удалить все лекарства и записи сахара?")
            .setPositiveButton("Да") { _, _ ->
                MedStorage.getList(this).forEach { MedStorage.cancelAllForMed(this, it.id) }
                MedStorage.saveList(this, emptyList()); MedStorage.saveSugarList(this, emptyList()); refreshList()
            }.setNegativeButton("Отмена", null).show()
    }

    private fun showReportDialog() {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(36, 24, 36, 24) }
        val cal = Calendar.getInstance(); val sdf = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())
        val endDef = sdf.format(cal.time); cal.add(Calendar.DAY_OF_YEAR, -7); val startDef = sdf.format(cal.time)
        val etStart = EditText(this).apply { setText(startDef) }; val etEnd = EditText(this).apply { setText(endDef) }
        layout.addView(TextView(this).apply { text = "Начало периода:" }); layout.addView(etStart)
        layout.addView(TextView(this).apply { text = "Конец периода:" }); layout.addView(etEnd)
        AlertDialog.Builder(this).setTitle("📄 Сформировать PDF-отчёт").setView(layout)
            .setPositiveButton("Скачать PDF") { _, _ ->
                reportStartStr = etStart.text.toString().trim().ifEmpty { startDef }
                reportEndStr = etEnd.text.toString().trim().ifEmpty { endDef }
                createPdfLauncher.launch("Otchet_${reportStartStr}_${reportEndStr}.pdf")
            }.setNegativeButton("Отмена", null).show()
    }
    private fun refreshList() {
        listContainer.removeAllViews()
        val list = MedStorage.getList(this)
        val sugarList = MedStorage.getSugarList(this)

        listContainer.addView(TextView(this).apply {
            text = "💊 График приёма лекарств"; textSize = 17f; setTextColor(Color.parseColor("#01579B")); setPadding(8, 8, 8, 12)
        })

        if (list.isEmpty()) {
            listContainer.addView(TextView(this).apply { text = "Нет активных лекарств."; setPadding(16, 4, 16, 16) })
        } else {
            for (med in list) {
                val cardBg = GradientDrawable().apply { setColor(Color.parseColor("#E6FFFFFF")); cornerRadius = 24f; setStroke(3, Color.parseColor("#80CBC4")) }
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = cardBg; setPadding(24, 18, 18, 18)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 14 }
                }
                val timesStr = med.times.joinToString(", ") { String.format("%02d:%02d", it.hour, it.minute) }
                val modeDesc = when (med.mode) {
                    0 -> "В день (${med.times.size} р.): $timesStr"
                    1 -> "Каждые ${med.intervalHours} ч. (старт $timesStr)"
                    else -> "По дням недели в $timesStr"
                }
                val info = TextView(this).apply {
                    text = "${med.name} ${if (med.dosage.isNotEmpty()) "(${med.dosage})" else ""}\n⏰ $modeDesc\n🍃 Осталось приёмов: ${med.remainingDoses}"
                    textSize = 14f; setTextColor(Color.parseColor("#1B5E20"))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val btnDel = Button(this).apply {
                    text = "✕"
                    setOnClickListener {
                        MedStorage.cancelAllForMed(this@MainActivity, med.id)
                        MedStorage.saveList(this@MainActivity, MedStorage.getList(this@MainActivity).filter { it.id != med.id })
                        refreshList()
                    }
                }
                card.addView(info); card.addView(btnDel); listContainer.addView(card)
            }
        }

        listContainer.addView(TextView(this).apply {
            text = "🩸 Дневник уровня сахара"; textSize = 17f; setTextColor(Color.parseColor("#004D40")); setPadding(8, 20, 8, 12)
        })

        if (sugarList.isEmpty()) {
            listContainer.addView(TextView(this).apply { text = "Записей пока нет."; setPadding(16, 4, 16, 20) })
        } else {
            for (rec in sugarList) {
                val borderColor = when { rec.value < 3.9f -> Color.parseColor("#0288D1"); rec.value > 7.8f -> Color.parseColor("#E65100"); else -> Color.parseColor("#43A047") }
                val cardBg = GradientDrawable().apply { setColor(Color.parseColor("#F2FFFFFF")); cornerRadius = 24f; setStroke(4, borderColor) }
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = cardBg; setPadding(24, 16, 18, 16)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 12 }
                }
                val info = TextView(this).apply {
                    text = "📅 ${rec.date} в ${rec.time} — ${rec.value} ммоль/л (${rec.note})"; textSize = 14f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val btnDel = Button(this).apply {
                    text = "✕"
                    setOnClickListener {
                        MedStorage.saveSugarList(this@MainActivity, MedStorage.getSugarList(this@MainActivity).filter { it.id != rec.id })
                        refreshList()
                    }
                }
                card.addView(info); card.addView(btnDel); listContainer.addView(card)
            }
        }
    }
    private fun showAddSugarDialog() {
        val scroll = ScrollView(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(36, 24, 36, 24); setBackgroundColor(Color.parseColor("#E0F2F1"))
        }
        scroll.addView(layout)

        val cal = Calendar.getInstance()
        val todayStr = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(cal.time)
        val etDate = EditText(this).apply { setText(todayStr) }
        val (timeBox, timeGetter) = createHorizontalTimePicker("Время замера", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))

        val valRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val etValue = EditText(this).apply {
            hint = "Сахар (ммоль/л), напр. 5.6"; inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val radioGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val rbFasting = RadioButton(this).apply { text = "Натощак"; isChecked = true }
        val rbAfter = RadioButton(this).apply { text = "После еды" }
        radioGroup.addView(rbFasting); radioGroup.addView(rbAfter)

        val btnMic = Button(this).apply {
            text = "🎤"
            setOnClickListener {
                startVoiceInput("Назовите показатель сахара") { spoken ->
                    parseSugarFromSpeech(spoken)?.let { etValue.setText(it.toString()) }
                    if (spoken.lowercase(Locale.getDefault()).contains("после")) rbAfter.isChecked = true
                }
            }
        }
        valRow.addView(etValue); valRow.addView(btnMic)
        layout.addView(TextView(this).apply { text = "Дата:" }); layout.addView(etDate); layout.addView(timeBox)
        layout.addView(valRow); layout.addView(radioGroup)

        AlertDialog.Builder(this).setTitle("🩸 Запись уровня сахара").setView(scroll)
            .setPositiveButton("Сохранить") { _, _ ->
                val rawVal = etValue.text.toString().replace(",", ".").toFloatOrNull()
                if (rawVal != null && rawVal > 0f) {
                    val slot = timeGetter(); val list = MedStorage.getSugarList(this)
                    list.add(0, SugarRecord(System.currentTimeMillis(), etDate.text.toString().trim().ifEmpty { todayStr },
                        String.format("%02d:%02d", slot.hour, slot.minute), rawVal, if (rbFasting.isChecked) "Натощак" else "После еды"))
                    MedStorage.saveSugarList(this, list); refreshList()
                }
            }.setNegativeButton("Отмена", null).show()
    }

    private fun createHorizontalTimePicker(label: String, defH: Int, defM: Int): Pair<LinearLayout, () -> TimeSlot> {
        var curH = defH; var curM = defM
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 12, 16, 12); setBackgroundColor(Color.parseColor("#F1F8E9")) }
        val tvTime = TextView(this).apply { text = "$label: ${String.format("%02d:%02d", curH, curM)}"; textSize = 16f; setTextColor(Color.parseColor("#01579B")) }
        val seekH = SeekBar(this).apply {
            max = 23; progress = curH
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { curH = p; tvTime.text = "$label: ${String.format("%02d:%02d", curH, curM)}" }
                override fun onStartTrackingTouch(s: SeekBar?) {}; override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        val seekM = SeekBar(this).apply {
            max = 59; progress = curM
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { curM = p; tvTime.text = "$label: ${String.format("%02d:%02d", curH, curM)}" }
                override fun onStartTrackingTouch(s: SeekBar?) {}; override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        box.addView(tvTime); box.addView(TextView(this).apply { text = "Часы:"; textSize = 12f }); box.addView(seekH)
        box.addView(TextView(this).apply { text = "Минуты:"; textSize = 12f }); box.addView(seekM)
        return Pair(box) { TimeSlot(curH, curM) }
    }
    private fun showAddDialog() {
        val scroll = ScrollView(this)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(36, 24, 36, 24); setBackgroundColor(Color.parseColor("#E1F5FE")) }
        scroll.addView(layout)

        val nameRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val etName = EditText(this).apply { hint = "Название лекарства"; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }
        val btnMic = Button(this).apply { text = "🎤"; setOnClickListener { startVoiceInput("Название") { etName.setText(it.replaceFirstChar { c -> c.uppercase() }) } } }
        nameRow.addView(etName); nameRow.addView(btnMic)

        val etDosage = EditText(this).apply { hint = "Дозировка (напр. 1 таб.)" }
        val spinnerMode = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("Ежедневно (X раз в день)", "Каждые N часов", "По дням недели"))
        }
        val detailsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val timeGetters = mutableListOf<() -> TimeSlot>(); var etIntRef: EditText? = null; val dayChecks = mutableMapOf<Int, CheckBox>()

        spinnerMode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                detailsBox.removeAllViews(); timeGetters.clear(); dayChecks.clear(); etIntRef = null
                when (pos) {
                    0 -> {
                        val spFreq = Spinner(this@MainActivity).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("1 раз", "2 раза", "3 раза", "4 раза")) }
                        val sliders = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
                        spFreq.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                            override fun onItemSelected(p2: AdapterView<*>?, v2: View?, fPos: Int, id2: Long) {
                                sliders.removeAllViews(); timeGetters.clear()
                                val defs = listOf(9, 14, 19, 22)
                                for (i in 0..fPos) { val (vw, gt) = createHorizontalTimePicker("Приём №${i + 1}", defs[i], 0); sliders.addView(vw); timeGetters.add(gt) }
                            }
                            override fun onNothingSelected(p2: AdapterView<*>?) {}
                        }
                        detailsBox.addView(spFreq); detailsBox.addView(sliders)
                    }
                    1 -> {
                        val etI = EditText(this@MainActivity).apply { hint = "Каждые N часов"; inputType = InputType.TYPE_CLASS_NUMBER; setText("8") }
                        etIntRef = etI; val (vw, gt) = createHorizontalTimePicker("Первый приём", 9, 0); timeGetters.add(gt); detailsBox.addView(etI); detailsBox.addView(vw)
                    }
                    2 -> {
                        val dRow = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
                        listOf("Пн" to Calendar.MONDAY, "Вт" to Calendar.TUESDAY, "Ср" to Calendar.WEDNESDAY, "Чт" to Calendar.THURSDAY, "Пт" to Calendar.FRIDAY, "Сб" to Calendar.SATURDAY, "Вс" to Calendar.SUNDAY).forEach { (lbl, d) ->
                            val cb = CheckBox(this@MainActivity).apply { text = lbl; textSize = 11f }; dayChecks[d] = cb; dRow.addView(cb)
                        }
                        val (vw, gt) = createHorizontalTimePicker("Время приёма", 10, 0); timeGetters.add(gt); detailsBox.addView(dRow); detailsBox.addView(vw)
                    }
                }
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        val etTotal = EditText(this).apply { hint = "Всего приёмов за курс"; inputType = InputType.TYPE_CLASS_NUMBER; setText("10") }
        layout.addView(nameRow); layout.addView(etDosage); layout.addView(spinnerMode); layout.addView(detailsBox); layout.addView(etTotal)

        AlertDialog.Builder(this).setTitle("🌿 Новое лекарство").setView(scroll)
            .setPositiveButton("Сохранить") { _, _ ->
                val name = etName.text.toString().trim(); val total = etTotal.text.toString().toIntOrNull() ?: 1; val times = timeGetters.map { it() }
                if (name.isNotEmpty() && total > 0 && times.isNotEmpty()) {
                    val med = Medicine((System.currentTimeMillis() % 100000).toInt(), name, etDosage.text.toString().trim(),
                        spinnerMode.selectedItemPosition, times, etIntRef?.text?.toString()?.toIntOrNull() ?: 8,
                        dayChecks.filter { it.value.isChecked }.keys.toList(), total)
                    val list = MedStorage.getList(this); list.add(med); MedStorage.saveList(this, list); MedStorage.scheduleAllForMed(this, med); refreshList()
                }
            }.setNegativeButton("Отмена", null).show()
    }

    private fun requestPermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (!am.canScheduleExactAlarms()) startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
        }
    }
}

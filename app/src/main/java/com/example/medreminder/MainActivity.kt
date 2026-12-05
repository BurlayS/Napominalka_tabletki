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
    val etDate = EditText(this).apply { setText(todayStr) }
    val (timeBox, timeGetter) = createHorizontalTimePicker(
        "Время замера",
        cal.get(Calendar.HOUR_OF_DAY),
        cal.get(Calendar.MINUTE)
    )

    val valRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    val etValue = EditText(this).apply {
        hint = "Сахар (ммоль/л), напр. 5.6"
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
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

    layout.addView(TextView(this).apply { text = "Дата:" })
    layout.addView(etDate)
    layout.addView(timeBox)
    layout.addView(valRow)
    layout.addView(radioGroup)

    AlertDialog.Builder(this)
        .setTitle("🩸 Запись уровня сахара")
        .setView(scroll)
        .setPositiveButton("Сохранить") { _, _ ->
            val rawVal = etValue.text.toString().replace(",", ".").toFloatOrNull()
            if (rawVal != null && rawVal > 0f) {
                val slot = timeGetter()
                val list = MedStorage.getSugarList(this)
                list.add(0, SugarRecord(
                    System.currentTimeMillis(),
                    etDate.text.toString().trim().ifEmpty { todayStr },
                    String.format("%02d:%02d", slot.hour, slot.minute),
                    rawVal,
                    if (rbFasting.isChecked) "Натощак" else "После еды"
                ))
                MedStorage.saveSugarList(this, list)
                refreshList()
            }
        }
        .setNegativeButton("Отмена", null)
        .show()
}
private fun createHorizontalTimePicker(label: String, defH: Int, defM: Int): Pair<LinearLayout, () -> TimeSlot> {
    var curH = defH
    var curM = defM
    val box = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(16, 12, 16, 12)
        setBackgroundColor(Color.parseColor("#F1F8E9"))
    }
    val tvTime = TextView(this).apply {
        text = "$label: ${String.format("%02d:%02d", curH, curM)}"
        textSize = 16f
        setTextColor(Color.parseColor("#01579B"))
    }
    val seekH = SeekBar(this).apply {
        max = 23; progress = curH
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                curH = p
                tvTime.text = "$label: ${String.format("%02d:%02d", curH, curM)}"
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
    }
    val seekM = SeekBar(this).apply {
        max = 59; progress = curM
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                curM = p
                tvTime.text = "$label: ${String.format("%02d:%02d", curH, curM)}"
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
    }
    box.addView(tvTime)
    box.addView(TextView(this).apply { text = "Часы:"; textSize = 12f }); box.addView(seekH)
    box.addView(TextView(this).apply { text = "Минуты:"; textSize = 12f }); box.addView(seekM)
    return Pair(box) { TimeSlot(curH, curM) }
}
private fun showAddDialog() {
    val scroll = ScrollView(this)
    val layout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(36, 24, 36, 24)
        setBackgroundColor(Color.parseColor("#E1F5FE"))
    }
    scroll.addView(layout)

    val nameRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    val etName = EditText(this).apply {
        hint = "Название лекарства"
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    }
    val btnMic = Button(this).apply {
        text = "🎤"
        setOnClickListener {
            startVoiceInput("Название лекарства") {
                etName.setText(it.replaceFirstChar { c -> c.uppercase() })
            }
        }
    }
    nameRow.addView(etName); nameRow.addView(btnMic)

    val etDosage = EditText(this).apply { hint = "Дозировка (напр. 1 таб.)" }
    val spinnerMode = Spinner(this).apply {
        adapter = ArrayAdapter(
            this@MainActivity,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("Ежедневно (X раз в день)", "Каждые N часов", "По дням недели")
        )
    }

    val detailsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val timeGetters = mutableListOf<() -> TimeSlot>()
    var etIntRef: EditText? = null
    val dayChecks = mutableMapOf<Int, CheckBox>()
    spinnerMode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
            detailsBox.removeAllViews(); timeGetters.clear(); dayChecks.clear(); etIntRef = null
            when (pos) {
                0 -> {
                    val spFreq = Spinner(this@MainActivity).apply {
                        adapter = ArrayAdapter(
                            this@MainActivity,
                            android.R.layout.simple_spinner_dropdown_item,
                            listOf("1 раз", "2 раза", "3 раза", "4 раза")
                        )
                    }
                    val sliders = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
                    spFreq.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                        override fun onItemSelected(p2: AdapterView<*>?, v2: View?, fPos: Int, id2: Long) {
                            sliders.removeAllViews(); timeGetters.clear()
                            val defs = listOf(9, 14, 19, 22)
                            for (i in 0..fPos) {
                                val (vw, gt) = createHorizontalTimePicker("Приём №${i + 1}", defs[i], 0)
                                sliders.addView(vw); timeGetters.add(gt)
                            }
                        }
                        override fun onNothingSelected(p2: AdapterView<*>?) {}
                    }
                    detailsBox.addView(spFreq); detailsBox.addView(sliders)
                }
                1 -> {
                    val etI = EditText(this@MainActivity).apply {
                        hint = "Каждые N часов"
                        inputType = InputType.TYPE_CLASS_NUMBER
                        setText("8")
                    }
                    etIntRef = etI
                    val (vw, gt) = createHorizontalTimePicker("Первый приём", 9, 0)
                    timeGetters.add(gt); detailsBox.addView(etI); detailsBox.addView(vw)
                }
                2 -> {
                    // Выбор дней недели и времени (восстановлено по переменным dayChecks)
                    val daysRow = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
                    val dayNames = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")
                    dayNames.forEachIndexed { idx, dName ->
                        val cb = CheckBox(this@MainActivity).apply { text = dName }
                        dayChecks[idx + 1] = cb
                        daysRow.addView(cb)
                    }
                    val (vw, gt) = createHorizontalTimePicker("Время приёма", 9, 0)
                    timeGetters.add(gt); detailsBox.addView(daysRow); detailsBox.addView(vw)
                }
            }
        }
        override fun onNothingSelected(p: AdapterView<*>?) {}
    }

    val etTotal = EditText(this).apply {
        hint = "Всего таблеток/доз в упаковке (необязательно)"
        inputType = InputType.TYPE_CLASS_NUMBER
    }

    layout.addView(nameRow)
    layout.addView(etDosage)
    layout.addView(spinnerMode)
    layout.addView(detailsBox)
    layout.addView(etTotal)

    AlertDialog.Builder(this)
        .setTitle("💊 Новое лекарство")
        .setView(scroll)
        .setPositiveButton("Сохранить") { _, _ ->
            val name = etName.text.toString().trim()
            if (name.isNotEmpty()) {
                val times = timeGetters.map { it() }
                val total = etTotal.text.toString().toIntOrNull() ?: 0
                val med = Medication(
                    (System.currentTimeMillis() % 100000).toInt(),
                    name,
                    etDosage.text.toString().trim(),
                    spinnerMode.selectedItemPosition,
                    times,
                    etIntRef?.text?.toString()?.toIntOrNull() ?: 8,
                    dayChecks.filter { it.value.isChecked }.keys.toList(),
                    total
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
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
        ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (!am.canScheduleExactAlarms()) {
            startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
        }
    }
}

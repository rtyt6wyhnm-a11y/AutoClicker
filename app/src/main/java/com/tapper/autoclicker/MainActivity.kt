package com.tapper.autoclicker

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private lateinit var cyclesEt: EditText
    private lateinit var stopEt: EditText
    private lateinit var cycleDelayEt: EditText
    private lateinit var randomEt: EditText
    private lateinit var listBox: LinearLayout
    private val rows = mutableListOf<Pair<EditText, EditText>>()

    private val match = ViewGroup.LayoutParams.MATCH_PARENT
    private val wrap = ViewGroup.LayoutParams.WRAP_CONTENT

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(40))
        }
        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)

        root.addView(title("Автокликер", 26f))
        status = TextView(this).apply { textSize = 15f; setPadding(0, dp(4), 0, dp(8)) }
        root.addView(status)

        root.addView(button("1. Включить службу доступности") { openAccessibility() })
        root.addView(button("2. Показать панель поверх экрана") { showPanel() })

        root.addView(title("Общие настройки", 19f))
        cyclesEt = field("Сколько циклов (0 = бесконечно)")
        stopEt = field("Остановить через, минут (0 = никогда)")
        cycleDelayEt = field("Пауза между циклами, мс")
        randomEt = field("Случайный разброс точки, px (0 = точно в точку)")

        root.addView(title("Действия — выполняются по кругу: 1 → 2 → 3 → …", 19f))
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(listBox)

        val addRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        addRow.addView(button("+ Тап") { addAction(ClickAction.TAP) }, LinearLayout.LayoutParams(0, wrap, 1f))
        addRow.addView(button("+ Свайп") { addAction(ClickAction.SWIPE) }, LinearLayout.LayoutParams(0, wrap, 1f))
        root.addView(addRow)

        root.addView(button("Сохранить") { saveAll(); toast("Сохранено") })

        root.addView(TextView(this).apply {
            textSize = 13f
            setPadding(0, dp(16), 0, 0)
            text = "Как пользоваться:\n" +
                    "• Позиции точек задаются на панели: перетащи цветные кружки пальцем туда, куда нужно жать.\n" +
                    "• Зелёный кружок — тап. Синий — свайп: залитый кружок = откуда, пустой = куда.\n" +
                    "• На панели: ▶ старт/стоп, +● добавить тап, +↕ добавить свайп, − удалить последнюю, ⚙ настройки, ✕ закрыть.\n" +
                    "• Тащить панель — за точки ⠿ сверху.\n" +
                    "• Пока кликер работает, кружки полупрозрачные и не мешают нажатиям.\n" +
                    "• Не ставь точки под саму панель — нажатие попадёт в неё."
        })
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
        loadAll()
    }

    override fun onPause() {
        saveAll()
        super.onPause()
    }

    // ------------------------------------------------------------ UI helpers

    private fun title(t: String, size: Float) = TextView(this).apply {
        text = t
        textSize = size
        setTypeface(null, Typeface.BOLD)
        setPadding(0, dp(14), 0, dp(4))
    }

    private fun button(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun numberInput(value: String) = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        setText(value)
        setSingleLine()
    }

    private fun field(label: String): EditText {
        root.addView(TextView(this).apply { text = label; textSize = 14f; setPadding(0, dp(6), 0, 0) })
        val et = numberInput("0")
        root.addView(et, LinearLayout.LayoutParams(match, wrap))
        return et
    }

    private fun numberRow(parent: LinearLayout, label: String, value: Long): EditText {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(TextView(this).apply { text = label; textSize = 14f }, LinearLayout.LayoutParams(0, wrap, 1f))
        val et = numberInput(value.toString())
        row.addView(et, LinearLayout.LayoutParams(dp(110), wrap))
        parent.addView(row)
        return et
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun EditText.longOr(def: Long) = text.toString().trim().toLongOrNull() ?: def
    private fun EditText.intOr(def: Int) = text.toString().trim().toIntOrNull() ?: def

    // ------------------------------------------------------------ логика

    private fun updateStatus() {
        status.text = if (AutoClickService.instance != null)
            "✅ Служба включена — можно показывать панель"
        else
            "❌ Служба выключена — нажми кнопку 1 и включи «Автокликер»"
    }

    private fun openAccessibility() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun showPanel() {
        saveAll()
        val s = AutoClickService.instance
        if (s?.overlay == null) {
            toast("Сначала включи службу «Автокликер» в спец. возможностях")
            openAccessibility()
            return
        }
        s.overlay?.show()
        moveTaskToBack(true)
    }

    private fun loadAll() {
        val c = Store.loadConfig(this)
        cyclesEt.setText(c.cycles.toString())
        stopEt.setText(c.stopAfterMin.toString())
        cycleDelayEt.setText(c.cycleDelayMs.toString())
        randomEt.setText(c.randomPx.toString())
        render(Store.loadActions(this))
    }

    private fun render(list: List<ClickAction>) {
        listBox.removeAllViews()
        rows.clear()
        if (list.isEmpty()) {
            listBox.addView(TextView(this).apply {
                text = "Пока нет действий. Добавь тап или свайп ниже или прямо на панели."
                textSize = 14f
                setPadding(0, dp(6), 0, dp(6))
            })
        }
        list.forEachIndexed { i, a ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = GradientDrawable().apply {
                    setColor(0x22888888)
                    cornerRadius = dp(12).toFloat()
                }
            }
            val head = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val kind = if (a.type == ClickAction.TAP) "Тап" else "Свайп"
            head.addView(TextView(this).apply {
                text = "№${i + 1} — $kind"
                textSize = 17f
                setTypeface(null, Typeface.BOLD)
            }, LinearLayout.LayoutParams(0, wrap, 1f))
            head.addView(button("Удалить") { deleteAction(i) })
            card.addView(head)

            val delay = numberRow(card, "Пауза после, мс", a.delayMs)
            val durLabel = if (a.type == ClickAction.TAP) "Длительность нажатия, мс" else "Длительность свайпа, мс"
            val dur = numberRow(card, durLabel, a.durationMs)
            rows.add(Pair(delay, dur))

            listBox.addView(card, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(8) })
        }
    }

    /** Сохраняем настройки, позиции точек не трогаем (их двигают на панели). */
    private fun saveAll() {
        val c = Config(
            cycles = cyclesEt.intOr(0).coerceAtLeast(0),
            stopAfterMin = stopEt.intOr(0).coerceAtLeast(0),
            randomPx = randomEt.intOr(0).coerceIn(0, 200),
            cycleDelayMs = cycleDelayEt.longOr(0).coerceAtLeast(0)
        )
        Store.saveConfig(this, c)

        val list = Store.loadActions(this)
        rows.forEachIndexed { i, (d, u) ->
            list.getOrNull(i)?.let {
                it.delayMs = d.longOr(it.delayMs).coerceAtLeast(0)
                it.durationMs = u.longOr(it.durationMs).coerceIn(1, 59_000)
            }
        }
        Store.saveActions(this, list)
        AutoClickService.instance?.overlay?.reload()
    }

    private fun addAction(type: Int) {
        saveAll()
        val list = Store.loadActions(this)
        list.add(ClickAction.create(this, type, list.size))
        Store.saveActions(this, list)
        AutoClickService.instance?.overlay?.reload()
        render(list)
    }

    private fun deleteAction(index: Int) {
        saveAll()
        val list = Store.loadActions(this)
        if (index in list.indices) list.removeAt(index)
        Store.saveActions(this, list)
        AutoClickService.instance?.overlay?.reload()
        render(list)
    }
}

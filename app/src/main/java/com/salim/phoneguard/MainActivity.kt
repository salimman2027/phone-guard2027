package com.salim.phoneguard

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var root: LinearLayout
    private lateinit var card: LinearLayout
    private lateinit var modeText: TextView
    private lateinit var timerText: TextView
    private lateinit var subText: TextView
    private lateinit var msgText: TextView
    private lateinit var powerSwitch: Switch
    private val statusViews = mutableListOf<Pair<TextView, () -> Boolean>>()
    private val accent = Color.parseColor("#0F766E")
    private val ui = Handler(Looper.getMainLooper())
    private var tick = 0

    /** خطوات الإعداد اللي اتعرضت في المرة دي (علشان ما نزنش) */
    private val asked = mutableSetOf<String>()
    private var dialogOpen = false

    private val ticker = object : Runnable {
        override fun run() {
            renderStatus()
            if (tick++ % 5 == 0) msgText.text = Alerts.whatsappLine()
            ui.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        Alerts.ensureChannel(this)
        if (!prefs.firstRunDone) {
            // أول مرة: نشغّل الحارس على طول
            prefs.firstRunDone = true
            prefs.enabled = true
            Scheduler.scheduleNextHourly(this)
        }
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        refreshPerms()
        WaListener.instance?.registerCalls()
        Status.update(this)
        tick = 0
        ui.removeCallbacks(ticker)
        ui.post(ticker)
        ui.postDelayed({ runWizard() }, 400)
    }

    override fun onPause() {
        super.onPause()
        ui.removeCallbacks(ticker)
    }

    // ---------- الصلاحيات ----------
    private fun hasNotifPerm() = Build.VERSION.SDK_INT < 33 ||
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun hasPhonePerm() =
        checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    private fun hasListener(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        val me = ComponentName(this, WaListener::class.java).flattenToString()
        return flat.split(":").any { it == me }
    }

    private fun ignoringBattery() =
        getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    /** معالج الإعداد: يطلب الصلاحية الناقصة واحدة واحدة أول ما تفتح التطبيق */
    private fun runWizard() {
        if (dialogOpen || isFinishing) return
        when {
            !hasNotifPerm() && "notif" !in asked -> {
                asked += "notif"
                if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            }
            !hasPhonePerm() && "phone" !in asked -> {
                asked += "phone"
                requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), 2)
            }
            !hasListener() && "listener" !in asked -> {
                asked += "listener"
                showListenerHelp()
            }
            !Scheduler.canExact(this) && "exact" !in asked -> {
                asked += "exact"
                ask("التنبيه في معاده بالظبط", "علشان التنبيه ييجي على رأس الساعة بالظبط، فعّل «المنبهات والتذكيرات» للتطبيق.") {
                    if (Build.VERSION.SDK_INT >= 31)
                        startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
                }
            }
            !ignoringBattery() && "battery" !in asked -> {
                asked += "battery"
                ask("البطارية", "علشان الموبايل ما يقفلش الحارس في الخلفية، اختار «سماح» في الرسالة الجاية.") { openBattery() }
            }
        }
    }

    private fun showListenerHelp() {
        dialogOpen = true
        AlertDialog.Builder(this)
            .setTitle("قراءة الإشعارات (لعد رسايل الواتس)")
            .setMessage(
                "1) اضغط «فتح الإعدادات» وفعّل «حارس الموبايل».\n\n" +
                    "⚠️ لو لقيته رمادي أو مكتوب «إعداد مقيد / Restricted setting»:\n" +
                    "اضغط «معلومات التطبيق» ← النقط التلاتة ⋮ فوق ← «السماح بالإعدادات المقيدة» ← وبعدين ارجع افتح الإعدادات وفعّله.\n\n" +
                    "التطبيق بيعد الإشعارات بس، ومش بيبعت أي حاجة لأي مكان."
            )
            .setPositiveButton("فتح الإعدادات") { _, _ ->
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
            .setNeutralButton("معلومات التطبيق") { _, _ -> openAppInfo() }
            .setNegativeButton("بعدين", null)
            .setOnDismissListener { dialogOpen = false }
            .show()
    }

    private fun ask(title: String, msg: String, action: () -> Unit) {
        dialogOpen = true
        AlertDialog.Builder(this)
            .setTitle(title).setMessage(msg)
            .setPositiveButton("تمام") { _, _ -> action() }
            .setNegativeButton("بعدين", null)
            .setOnDismissListener { dialogOpen = false }
            .show()
    }

    private fun openAppInfo() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun openBattery() {
        try {
            @Suppress("BatteryLife")
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    // ---------- الحالة ----------
    private fun fmt(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, sec) else String.format("%02d:%02d", m, sec)
    }

    private fun renderStatus() {
        val now = System.currentTimeMillis()
        val (bg, mode, timer, sub) = when (Status.mode(this)) {
            Status.Mode.OFF -> Quad("#6B7280", "🔴 الحارس متوقف", "—", "شغّله من المفتاح اللي تحت")
            Status.Mode.SESSION -> Quad(
                "#15803D", "🟢 وقت الاستخدام شغال", fmt(prefs.sessionEnd - now),
                "فاضل الوقت ده وبعدها لازم تسيب الموبايل (الساعة ${Status.hhmm(prefs.sessionEnd)})"
            )
            Status.Mode.WAITING -> {
                val n = prefs.nextAlertAt()
                Quad("#B45309", "⏳ وقت راحة — سيب الموبايل", fmt(n - now), "التنبيه الجاي الساعة ${Status.hhmm(n)}")
            }
            Status.Mode.NIGHT -> {
                val n = prefs.nextAlertAt()
                Quad("#1E3A8A", "🌙 برة المواعيد", fmt(n - now), "التنبيهات هتبدأ الساعة ${Status.hhmm(n)}")
            }
        }
        (card.background as GradientDrawable).setColor(Color.parseColor(bg))
        modeText.text = mode
        timerText.text = timer
        subText.text = sub
        if (powerSwitch.isChecked != prefs.enabled) powerSwitch.isChecked = prefs.enabled
    }

    private data class Quad(val a: String, val b: String, val c: String, val d: String)

    // ---------- الواجهة ----------
    private fun buildUi() {
        val scroll = ScrollView(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(24), dp(18), dp(40))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        scroll.addView(root)
        setContentView(scroll)

        root.addView(TextView(this).apply {
            text = "⏰ حارس الموبايل"
            textSize = 24f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(accent)
        })

        // كارت الحالة
        card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(18), dp(16), dp(18))
            background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(accent) }
        }
        modeText = TextView(this).apply { textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setTypeface(typeface, Typeface.BOLD) }
        timerText = TextView(this).apply { textSize = 46f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setTypeface(Typeface.MONOSPACE, Typeface.BOLD) }
        subText = TextView(this).apply { textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER }
        card.addView(modeText); card.addView(timerText); card.addView(subText)
        root.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        // الرسايل
        msgText = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.parseColor("#111827"))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(Color.parseColor("#ECFDF5")) }
        }
        root.addView(msgText, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        powerSwitch = Switch(this).apply {
            text = "تشغيل الحارس"
            textSize = 18f
            isChecked = prefs.enabled
            setPadding(0, dp(14), 0, dp(6))
            setOnCheckedChangeListener { _, on ->
                if (on == prefs.enabled) return@setOnCheckedChangeListener
                prefs.enabled = on
                if (on) Scheduler.scheduleNextHourly(this@MainActivity)
                else { Scheduler.cancelAll(this@MainActivity); prefs.sessionEnd = 0L }
                Status.update(this@MainActivity)
                renderStatus()
            }
        }
        root.addView(powerSwitch)

        root.addView(button("▶️ ابدأ ربع ساعة استخدام دلوقتي") {
            if (!prefs.enabled) { prefs.enabled = true; Scheduler.scheduleNextHourly(this) }
            Alerts.hourly(applicationContext) {}
            renderStatus()
        })

        // الصلاحيات
        section("الصلاحيات (اضغط على اللي عليه ❌)")
        permRow("الإشعارات", ::hasNotifPerm) {
            if (Build.VERSION.SDK_INT >= 33 && "notif2" !in asked) {
                asked += "notif2"; requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            } else openAppInfo()
        }
        permRow("قراءة إشعارات الواتس (لعد الرسايل)", ::hasListener) { showListenerHelp() }
        permRow("حالة المكالمات (للرنة المميزة)", ::hasPhonePerm) {
            if ("phone2" !in asked) {
                asked += "phone2"; requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), 2)
            } else openAppInfo()
        }
        permRow("التنبيه في معاده بالظبط", { Scheduler.canExact(this) }) {
            if (Build.VERSION.SDK_INT >= 31)
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
        }
        permRow("استثناء من توفير البطارية", ::ignoringBattery) { openBattery() }
        root.addView(note("💡 سامسونج: الإعدادات ← البطارية ← حدود استخدام الخلفية ← خلي «حارس الموبايل» في «التطبيقات غير الخاملة أبداً»."))

        // المواعيد
        section("المواعيد")
        root.addView(note("التنبيه بيشتغل على رأس كل ساعة في الفترة دي بس:"))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        row.addView(label("من الساعة"))
        row.addView(picker(0, 23, prefs.fromHour) { prefs.fromHour = it; Status.update(this) })
        row.addView(label("  لحد الساعة"))
        row.addView(picker(0, 23, prefs.toHour) { prefs.toHour = it; Status.update(this) })
        root.addView(row)

        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        row2.addView(label("مدة الاستخدام"))
        row2.addView(picker(5, 60, prefs.sessionMinutes) { prefs.sessionMinutes = it })
        row2.addView(label("دقيقة"))
        root.addView(row2)

        // المكالمات
        section("المكالمات")
        root.addView(CheckBox(this).apply {
            text = "رنة مميزة للمكالمات لما الموبايل صامت أو فيبريشن"
            isChecked = prefs.ringEnabled
            setOnCheckedChangeListener { _, c -> prefs.ringEnabled = c }
        })
        root.addView(CheckBox(this).apply {
            text = "شغّل الرنة المميزة دايماً (حتى والصوت شغال)"
            isChecked = prefs.ringAlways
            setOnCheckedChangeListener { _, c -> prefs.ringAlways = c }
        })

        // تجربة
        section("جرّب الأصوات")
        root.addView(button("🔔 صوت تنبيه الساعة") { Alerts.hourly(applicationContext, test = true) {} })
        root.addView(button("⛔ صوت «سيب الموبايل»") { Alerts.end(applicationContext, test = true) {} })
        root.addView(button("📞 الرنة المميزة") { RingPlayer.test(applicationContext) })
    }

    private fun refreshPerms() {
        for ((tv, check) in statusViews) {
            val ok = check()
            tv.text = (if (ok) "✅ " else "❌ ") + (tv.tag as String)
            tv.setTextColor(if (ok) Color.parseColor("#166534") else Color.parseColor("#B91C1C"))
        }
    }

    private fun permRow(title: String, check: () -> Boolean, action: () -> Unit) {
        val tv = TextView(this).apply {
            tag = title
            textSize = 16f
            setPadding(0, dp(10), 0, dp(10))
            setOnClickListener { if (!check()) action() }
        }
        statusViews += tv to check
        root.addView(tv)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshPerms()
        WaListener.instance?.registerCalls()
        ui.postDelayed({ runWizard() }, 400)
    }

    private fun section(t: String) = root.addView(TextView(this).apply {
        text = t
        textSize = 18f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(accent)
        setPadding(0, dp(22), 0, dp(6))
    })

    private fun note(t: String) = TextView(this).apply {
        text = t
        textSize = 14f
        setTextColor(Color.DKGRAY)
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun label(t: String) = TextView(this).apply { text = t; textSize = 15f; setPadding(dp(6), 0, dp(6), 0) }

    private fun picker(min: Int, max: Int, value: Int, onChange: (Int) -> Unit) = NumberPicker(this).apply {
        minValue = min
        maxValue = max
        this.value = value.coerceIn(min, max)
        setOnValueChangedListener { _, _, v -> onChange(v) }
    }

    private fun button(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    @Suppress("unused")
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}

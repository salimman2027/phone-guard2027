package com.salim.phoneguard

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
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
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.Calendar

class MainActivity : Activity() {

    // ---------- الألوان ----------
    private fun c(s: String) = Color.parseColor(s)
    private val NAVY = Color.parseColor("#0B2545")
    private val NAVY2 = Color.parseColor("#13496B")
    private val BG = Color.parseColor("#F2F4F7")
    private val TXT = Color.parseColor("#0F172A")
    private val MUTED = Color.parseColor("#64748B")
    private val LINE = Color.parseColor("#E8EBF0")
    private val ACC = Color.parseColor("#0EA5A4")
    private val accent = ACC

    private lateinit var prefs: Prefs
    private lateinit var root: LinearLayout
    private lateinit var mainScroll: ScrollView
    private lateinit var settingsPage: LinearLayout
    private lateinit var permWarn: View
    private var inSettings = false
    private lateinit var modeText: TextView
    private lateinit var timerText: TextView
    private lateinit var subText: TextView
    private lateinit var greetText: TextView
    private lateinit var useText: TextView
    private lateinit var useBar: ProgressBar
    private lateinit var waNum: TextView
    private lateinit var waSub: TextView
    private lateinit var callNum: TextView
    private lateinit var callSub: TextView
    private lateinit var extInfo: TextView
    private lateinit var bankCard: View
    private lateinit var bankText: TextView
    private lateinit var powerSwitch: Switch
    private lateinit var ringSwitch: Switch
    private val statusViews = mutableListOf<Pair<TextView, () -> Boolean>>()
    private val valueViews = mutableListOf<Pair<TextView, () -> String>>()
    private val ui = Handler(Looper.getMainLooper())
    private var tick = 0

    /** خطوات الإعداد اللي اتعرضت في المرة دي (علشان ما نزنش) */
    private val asked = mutableSetOf<String>()
    private var dialogOpen = false

    private val ticker = object : Runnable {
        override fun run() {
            renderStatus()
            if (tick++ % 5 == 0) renderCards()
            ui.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        Alerts.ensureChannel(this)
        silenceIfAsked(intent)
        if (!prefs.firstRunDone) {
            // أول مرة: نشغّل الحارس على طول
            prefs.firstRunDone = true
            prefs.enabled = true
            Scheduler.scheduleNextHourly(this)
        }
        if (prefs.enabled) Scheduler.scheduleReport(this)
        window.statusBarColor = NAVY
        buildUi()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        silenceIfAsked(intent)
    }

    /** فتح التطبيق من إشعار «خلصت المهلة» يسكّت الصوت */
    private fun silenceIfAsked(i: Intent?) {
        if (i?.getBooleanExtra("silence", false) == true) {
            Speaker.stop()
            Sound.cancelVibration(this)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPerms()
        refreshValues()
        WaListener.instance?.registerCalls()
        Status.update(this)
        if (::ringSwitch.isInitialized && ringSwitch.isChecked != prefs.ringEnabled) ringSwitch.isChecked = prefs.ringEnabled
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
            !Calls.has(this) && "calllog" !in asked -> {
                asked += "calllog"
                requestPermissions(arrayOf(Manifest.permission.READ_CALL_LOG), 3)
            }
            !hasListener() && "listener" !in asked -> {
                asked += "listener"
                showListenerHelp()
            }
            !Nav.hasUsageAccess(this) && "usage" !in asked -> {
                asked += "usage"
                ask(
                    "الوصول لبيانات الاستخدام",
                    "علشان وقت الخرايط ما يتحسبش عليك، فعّل «حارس الموبايل» في الشاشة الجاية."
                ) { openUsageAccess() }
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

    private fun openUsageAccess() {
        try {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        } catch (_: Exception) {
            openAppInfo()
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
        val (mode, timer, sub) = when (Status.mode(this)) {
            Status.Mode.OFF -> Triple("🔴  الحارس متوقف", "--:--", "شغّله من «تشغيل الحارس» تحت")
            Status.Mode.SESSION -> Triple(
                "🟢  وقت الاستخدام شغال", fmt(prefs.sessionEnd - now),
                "بيخلص الساعة ${Status.hhmm(prefs.sessionEnd)}"
            )
            Status.Mode.WAITING -> {
                val n = prefs.nextAlertAt()
                Triple("⏳  وقت راحة — سيب الموبايل", fmt(n - now), "التنبيه الجاي الساعة ${Status.hhmm(n)}")
            }
            Status.Mode.DONE -> Triple(
                "🎯  خلصت وقتك النهارده", Usage.dur(Usage.todaySec(this)),
                "عديت هدفك، مفيش تنبيهات تاني لحد بكرة"
            )
            Status.Mode.NIGHT -> {
                val n = prefs.nextAlertAt()
                Triple("🌙  برة المواعيد", fmt(n - now), "التنبيهات هتبدأ الساعة ${Status.hhmm(n)}")
            }
        }
        modeText.text = mode
        timerText.text = timer
        subText.text = sub
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        greetText.text = if (h < 12) "صباح الخير ☀️" else "مساء الخير 🌙"
        if (powerSwitch.isChecked != prefs.enabled) powerSwitch.isChecked = prefs.enabled
    }

    // ---------- أدوات التصميم ----------
    private fun round(color: Int, r: Int) = GradientDrawable().apply { cornerRadius = dp(r).toFloat(); setColor(color) }

    private fun tv(t: String, size: Float, color: Int = TXT, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color)
        if (bold) setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
    }

    private fun cardBox() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = round(Color.WHITE, 20)
        elevation = dp(3).toFloat()
    }

    private fun lp(top: Int = 12) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }

    private fun iconCircle(emoji: String, bg: Int, size: Int = 44) = TextView(this).apply {
        text = emoji; textSize = size / 2.6f; gravity = Gravity.CENTER
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(bg) }
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }

    private fun h12(h: Int): String = when {
        h == 0 -> "12 ص"
        h < 12 -> "$h ص"
        h == 12 -> "12 م"
        else -> "${h - 12} م"
    }

    // ---------- الواجهة ----------
    private fun buildUi() {
        val mainRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(BG)
        }
        mainScroll = ScrollView(this).apply { addView(mainRoot); setBackgroundColor(BG) }
        root = mainRoot

        // ===== الهيدر =====
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(64))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(NAVY, NAVY2)).apply {
                cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, dp(28).toFloat(), dp(28).toFloat(), dp(28).toFloat(), dp(28).toFloat())
            }
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        greetText = tv("", 14f, c("#B6C6D8"))
        titles.addView(greetText)
        titles.addView(tv("حارس الموبايل", 22f, Color.WHITE, true))
        top.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(TextView(this).apply {
            text = "⚙️"; textSize = 20f; gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x26FFFFFF) }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            setOnClickListener { showSettings(true) }
        })
        header.addView(top)

        modeText = tv("", 14f, Color.WHITE).apply {
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = round(0x26FFFFFF, 20)
        }
        header.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER; addView(modeText)
        }, lp(22))
        timerText = tv("", 52f, Color.WHITE).apply {
            gravity = Gravity.CENTER; setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL))
        }
        header.addView(timerText, lp(6))
        subText = tv("", 14f, c("#C9D6E3")).apply { gravity = Gravity.CENTER }
        header.addView(subText)

        // الاستخدام مع شريط التقدم
        val useRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = round(0x1FFFFFFF, 16)
            setOnClickListener { showHistory() }
        }
        val useTop = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        useTop.addView(tv("📱 استخدام النهارده", 14f, Color.WHITE), LinearLayout.LayoutParams(0, -2, 1f))
        useText = tv("", 14f, Color.WHITE, true)
        useTop.addView(useText)
        useRow.addView(useTop)
        useBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progressBackgroundTintList = ColorStateList.valueOf(0x40FFFFFF)
            progressTintList = ColorStateList.valueOf(ACC)
        }
        useRow.addView(useBar, LinearLayout.LayoutParams(-1, dp(8)).apply { topMargin = dp(8) })
        useRow.addView(tv("السجل ‹", 12f, c("#B6C6D8")).apply { gravity = Gravity.END; setPadding(0, dp(4), 0, 0) })
        header.addView(useRow, lp(18))
        root.addView(header)

        // ===== المحتوى =====
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(32))
        }
        root.addView(body, LinearLayout.LayoutParams(-1, -2).apply { topMargin = -dp(44) })
        root = body

        // إجراءات سريعة
        val quick = cardBox().apply { setPadding(dp(8), dp(16), dp(8), dp(12)) }
        val qRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun qBtn(icon: String, label: String, bg: Int, onClick: () -> Unit) {
            val b = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                setOnClickListener { onClick() }
            }
            b.addView(iconCircle(icon, bg, 50))
            b.addView(tv(label, 13f, TXT, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) })
            qRow.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
        }
        qBtn("▶️", "ابدأ", c("#E0F2F1")) {
            if (!prefs.enabled) { prefs.enabled = true; Scheduler.scheduleNextHourly(this) }
            Alerts.hourly(applicationContext) {}
            renderStatus()
        }
        for (m in listOf(10, 15, 30)) qBtn("⏱️", "+$m د", c("#EEF2FF")) {
            Alerts.extend(applicationContext, m)
            renderStatus(); renderCards()
            Toast.makeText(this, "اتمدد $m دقيقة ⏱️", Toast.LENGTH_SHORT).show()
        }
        quick.addView(qRow)
        extInfo = tv("", 12f, MUTED).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0) }
        quick.addView(extInfo)
        root.addView(quick, lp(0))

        // تحذير الصلاحيات
        permWarn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = round(c("#FEF2F2"), 16)
            addView(tv("⚠️", 18f))
            addView(tv("فيه صلاحيات ناقصة — اضغط تكمّلها", 14f, c("#B91C1C"), true).apply { setPadding(dp(10), 0, 0, 0) },
                LinearLayout.LayoutParams(0, -2, 1f))
            addView(tv("‹", 18f, c("#B91C1C")))
            setOnClickListener { showSettings(true) }
            visibility = View.GONE
        }
        root.addView(permWarn, lp(12))

        // الرصيد القديم
        bankText = tv("", 15f, c("#713F12"), true)
        bankCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = round(c("#FEF3C7"), 16)
            addView(iconCircle("💰", c("#FDE68A"), 40))
            addView(bankText.apply { setPadding(dp(12), 0, dp(8), 0) }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(tv("استخدم", 14f, Color.WHITE, true).apply {
                setPadding(dp(14), dp(6), dp(14), dp(6)); background = round(c("#CA8A04"), 14)
            })
            visibility = View.GONE
            setOnClickListener {
                val m = Bank.minutes(this@MainActivity)
                Bank.use(applicationContext)
                renderStatus(); renderCards()
                Toast.makeText(this@MainActivity, "اتضاف $m دقيقة من رصيدك 💰", Toast.LENGTH_SHORT).show()
            }
        }
        root.addView(bankCard, lp(12))

        // الكروت: الواتس والمكالمات
        val grid = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val wa = statCard("💬", c("#DCFCE7"), "رسايل الواتس") { showWaDetails() }
        waNum = wa.second; waSub = wa.third
        val cl = statCard("📞", c("#FEE2E2"), "مكالمات فايتة") { showCallDetails() }
        callNum = cl.second; callSub = cl.third
        grid.addView(wa.first, LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = dp(6) })
        grid.addView(cl.first, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(6) })
        root.addView(grid, lp(12))

        // تشغيل الحارس
        val sw = cardBox()
        powerSwitch = Switch(this).apply {
            isChecked = prefs.enabled
            setOnCheckedChangeListener { _, on ->
                if (on == prefs.enabled) return@setOnCheckedChangeListener
                prefs.enabled = on
                if (on) { Scheduler.scheduleNextHourly(this@MainActivity); Scheduler.scheduleReport(this@MainActivity) }
                else { Scheduler.cancelAll(this@MainActivity); prefs.sessionEnd = 0L }
                Status.update(this@MainActivity)
                renderStatus()
            }
        }
        addRow(sw, "🛡️", c("#E0F2FE"), "تشغيل الحارس", "تنبيه كل ساعة ومتابعة وقت الاستخدام", powerSwitch, null)
        root.addView(sw, lp(12))

        buildSettings()
        root = mainRoot
        setContentView(mainScroll)
    }

    /** كارت إحصائية (الواتس / المكالمات) */
    private fun statCard(icon: String, iconBg: Int, title: String, onClick: () -> Unit): Triple<View, TextView, TextView> {
        val c = cardBox().apply {
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setOnClickListener { onClick() }
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(iconCircle(icon, iconBg, 38))
        top.addView(tv(title, 14f, MUTED, true).apply { setPadding(dp(8), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(tv("‹", 18f, MUTED))
        c.addView(top)
        val num = tv("…", 40f, TXT, true).apply { setPadding(0, dp(8), 0, 0) }
        val sub = tv("", 12f, MUTED).apply { maxLines = 3 }
        c.addView(num); c.addView(sub)
        return Triple(c, num, sub)
    }

    /** صف داخل كارت: أيقونة + عنوان + وصف + عنصر في الآخر */
    private fun addRow(group: LinearLayout, icon: String, iconBg: Int, title: String, sub: String, trailing: View?, onClick: (() -> Unit)?) {
        if (group.childCount > 0) group.addView(View(this).apply { setBackgroundColor(LINE) },
            LinearLayout.LayoutParams(-1, dp(1)).apply { marginStart = dp(68) })
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            if (onClick != null) setOnClickListener { onClick() }
        }
        row.addView(iconCircle(icon, iconBg, 40))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0) }
        texts.addView(tv(title, 15f, TXT, true))
        if (sub.isNotEmpty()) texts.addView(tv(sub, 12f, MUTED))
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        if (trailing != null) row.addView(trailing)
        group.addView(row)
    }

    private fun group(title: String): LinearLayout {
        root.addView(tv(title, 13f, MUTED, true).apply { setPadding(dp(6), 0, dp(6), 0) }, lp(20))
        val g = cardBox()
        root.addView(g, lp(8))
        return g
    }

    private fun valueText(get: () -> String): TextView {
        val t = tv(get() + "  ‹", 14f, ACC, true)
        valueViews += t to get
        return t
    }

    private fun refreshValues() {
        for ((t, get) in valueViews) t.text = get() + "  ‹"
    }

    // ---------- شاشة الإعدادات ----------
    private fun buildSettings() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(BG)
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(14), dp(16), dp(14))
            setBackgroundColor(NAVY)
        }
        bar.addView(tv("→", 24f, Color.WHITE).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setOnClickListener { showSettings(false) }
        })
        bar.addView(tv("الإعدادات", 20f, Color.WHITE, true))
        page.addView(bar)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(32))
        }
        page.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        settingsPage = page
        root = body

        // الصلاحيات
        val gp = group("الصلاحيات")
        permRow(gp, "🔔", c("#FEF3C7"), "الإشعارات", "لعرض التنبيهات", ::hasNotifPerm) {
            if (Build.VERSION.SDK_INT >= 33 && "notif2" !in asked) {
                asked += "notif2"; requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            } else openAppInfo()
        }
        permRow(gp, "💬", c("#DCFCE7"), "قراءة الإشعارات", "عد رسايل الواتس ووقت الاستخدام", ::hasListener) { showListenerHelp() }
        permRow(gp, "🗺️", c("#E0F2FE"), "بيانات الاستخدام", "علشان وقت الخرايط ما يتحسبش", { Nav.hasUsageAccess(this) }) { openUsageAccess() }
        permRow(gp, "📒", c("#FEE2E2"), "سجل المكالمات", "المكالمات الفايتة", { Calls.has(this) }) {
            if ("calllog2" !in asked) {
                asked += "calllog2"; requestPermissions(arrayOf(Manifest.permission.READ_CALL_LOG), 3)
            } else openAppInfo()
        }
        permRow(gp, "📞", c("#EDE9FE"), "حالة المكالمات", "الرنة المميزة ومعرفة إنك في مكالمة", ::hasPhonePerm) {
            if ("phone2" !in asked) {
                asked += "phone2"; requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), 2)
            } else openAppInfo()
        }
        permRow(gp, "⏰", c("#E0F2F1"), "التنبيه في معاده", "منبهات وتذكيرات", { Scheduler.canExact(this) }) {
            if (Build.VERSION.SDK_INT >= 31)
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
        }
        permRow(gp, "🔋", c("#F1F5F9"), "البطارية", "علشان ما يتقفلش في الخلفية", ::ignoringBattery) { openBattery() }

        // المواعيد
        val gs = group("المواعيد والهدف")
        addRow(gs, "🕗", c("#E0F2FE"), "مواعيد التنبيه", "كل ساعة في الفترة دي (واليوم بيبدأ من أولها)",
            valueText { "${h12(prefs.fromHour)} – ${h12(prefs.toHour)}" }) {
            rangeDialog("مواعيد التنبيه", prefs.fromHour, prefs.toHour) { f, t ->
                prefs.fromHour = f; prefs.toHour = t
                Status.update(this); if (prefs.enabled) Scheduler.scheduleReport(this)
            }
        }
        addRow(gs, "🔊", c("#FEF3C7"), "فترة الصوت", "برّاها تنبيه الساعة يبقى اهتزاز بس",
            valueText { "${h12(prefs.soundFrom)} – ${h12(prefs.soundTo)}" }) {
            rangeDialog("فترة الصوت", prefs.soundFrom, prefs.soundTo) { f, t -> prefs.soundFrom = f; prefs.soundTo = t }
        }
        val tgtValues = (2..40).map { it * 15 }
        addRow(gs, "🎯", c("#DCFCE7"), "الهدف اليومي", "أقصى وقت استخدام في اليوم",
            valueText { Usage.dur(Usage.target(this) * 60L) }) {
            pickDialog("الهدف اليومي", tgtValues.map { Usage.dur(it * 60L) }, tgtValues.indexOfFirst { it >= Usage.target(this) }.coerceAtLeast(0)) {
                Usage.setTarget(this, tgtValues[it])
            }
        }
        val sesValues = (1..12).map { it * 5 }
        addRow(gs, "⏳", c("#EDE9FE"), "مدة الاستخدام", "بعد كل تنبيه ساعة",
            valueText { "${prefs.sessionMinutes} د" }) {
            pickDialog("مدة الاستخدام", sesValues.map { "$it دقيقة" }, sesValues.indexOfFirst { it >= prefs.sessionMinutes }.coerceAtLeast(0)) {
                prefs.sessionMinutes = sesValues[it]
            }
        }

        // المكالمات
        val gc = group("المكالمات")
        ringSwitch = Switch(this).apply {
            isChecked = prefs.ringEnabled
            setOnCheckedChangeListener { _, v -> prefs.ringEnabled = v; RingTile.refresh(this@MainActivity) }
        }
        addRow(gc, "📳", c("#FEE2E2"), "الرنة المميزة", "مرة واحدة والموبايل صامت — زرار الباور يسكّتها", ringSwitch, null)
        addRow(gc, "🔁", c("#F1F5F9"), "الرنة دايماً", "حتى والصوت شغال", Switch(this).apply {
            isChecked = prefs.ringAlways
            setOnCheckedChangeListener { _, v -> prefs.ringAlways = v }
        }, null)

        // الأصوات
        val gt = group("جرّب الأصوات")
        val play = { tv("▶", 16f, ACC, true) }
        addRow(gt, "⏰", c("#E0F2F1"), "تنبيه الساعة", "تشيك تشيك", play()) { Alerts.hourly(applicationContext, test = true) {} }
        addRow(gt, "🗣️", c("#FEF3C7"), "«من فضلك اترك الموبايل»", "تنبيه انتهاء المهلة", play()) { Alerts.end(applicationContext, test = true) {} }
        addRow(gt, "📞", c("#FEE2E2"), "الرنة المميزة", "", play()) { RingPlayer.test(applicationContext) }

        // مساعدة
        val gh = group("نصايح")
        addRow(gh, "💡", c("#F1F5F9"), "سامسونج", "البطارية ← حدود استخدام الخلفية ← خلي التطبيق في «غير الخاملة أبداً»", null, null)
        addRow(gh, "🔕", c("#F1F5F9"), "في اجتماع؟", "شغّل «عدم الإزعاج» أو زرار «الرنة المميزة» من القائمة اللي فوق", null, null)
        addRow(gh, "🗣️", c("#F1F5F9"), "الصوت العربي", "لو سمعت نغمة بدل الكلام: الإعدادات ← تحويل النص إلى كلام ← العربية", null, null)
        root.addView(tv("حارس الموبايل • نسخة ${packageManager.getPackageInfo(packageName, 0).versionName}", 12f, MUTED).apply {
            gravity = Gravity.CENTER
        }, lp(20))
    }

    private fun rangeDialog(title: String, from: Int, to: Int, onSave: (Int, Int) -> Unit) {
        val labels = (0..23).map { h12(it) }.toTypedArray()
        fun p(v: Int) = NumberPicker(this).apply { minValue = 0; maxValue = 23; displayedValues = labels; value = v }
        val a = p(from); val b = p(to)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            addView(tv("من", 15f, MUTED)); addView(a)
            addView(tv("  لحد", 15f, MUTED)); addView(b)
        }
        AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton("حفظ") { _, _ -> onSave(a.value, b.value); refreshValues() }
            .setNegativeButton("إلغاء", null).show()
    }

    private fun pickDialog(title: String, labels: List<String>, current: Int, onSave: (Int) -> Unit) {
        val p = NumberPicker(this).apply {
            minValue = 0; maxValue = labels.size - 1; displayedValues = labels.toTypedArray(); value = current
        }
        AlertDialog.Builder(this).setTitle(title).setView(p)
            .setPositiveButton("حفظ") { _, _ -> onSave(p.value); refreshValues() }
            .setNegativeButton("إلغاء", null).show()
    }

    private fun showSettings(on: Boolean) {
        inSettings = on
        refreshPerms()
        refreshValues()
        if (on) setContentView(settingsPage) else setContentView(mainScroll)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (inSettings) showSettings(false) else super.onBackPressed()
    }

    private fun renderCards() {
        val used = Usage.todaySec(this)
        val tgt = Usage.target(this) * 60L
        useText.text = "${Usage.dur(used)} / ${Usage.dur(tgt)}"
        useBar.progress = if (tgt > 0) ((used * 1000) / tgt).toInt().coerceIn(0, 1000) else 0
        useBar.progressTintList = ColorStateList.valueOf(if (used > tgt) c("#F87171") else ACC)
        if (WaListener.instance == null) useText.text = "فعّل قراءة الإشعارات"
        val bm = Bank.minutes(this)
        bankCard.visibility = if (bm > 0) View.VISIBLE else View.GONE
        bankText.text = "ليك $bm دقيقة قديمة من وقتك"
        val (ext, extMin) = Usage.extToday(this)
        extInfo.text = if (ext == 0) "ما مددتش ولا مرة النهارده 👌" else "مددت النهارده $ext مرة ($extMin دقيقة) — بيتحسب عليك"
        val s = WaListener.stats()
        if (s == null) {
            waNum.text = "؟"; waSub.text = "فعّل «قراءة الإشعارات»"
        } else {
            waNum.text = s.messages.toString()
            waSub.text = if (s.messages == 0) "مفيش رسايل مستنية رد 👌" else "من ${s.chats} محادثة مستنية رد"
        }
        val calls = Calls.unreturned(this)
        if (calls == null) {
            callNum.text = "؟"; callSub.text = "اسمح بـ«سجل المكالمات»"
        } else {
            val total = calls.sumOf { it.count }
            callNum.text = total.toString()
            callSub.text = if (total == 0) "مفيش مكالمات فايتة 👌" else "من ${calls.size} شخص لسه مارجعتلهمش"
        }
    }

    private fun ago(t: Long): String {
        val m = ((System.currentTimeMillis() - t) / 60_000L).coerceAtLeast(0)
        return when {
            m < 1 -> "دلوقتي"
            m < 60 -> "من $m دقيقة"
            else -> "الساعة ${Status.hhmm(t)}"
        }
    }

    private fun listRow(title: String, sub: String, badge: String, onClick: (() -> Unit)?): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            if (onClick != null) { isClickable = true; setOnClickListener { onClick() } }
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply {
            text = title; textSize = 17f; setTextColor(Color.parseColor("#111827")); setTypeface(typeface, Typeface.BOLD)
        })
        if (sub.isNotEmpty()) texts.addView(TextView(this).apply {
            text = sub; textSize = 14f; setTextColor(Color.DKGRAY); maxLines = 2
        })
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        if (badge.isNotEmpty()) row.addView(TextView(this).apply {
            text = badge; textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(accent) }
        })
        return row
    }

    private fun showList(title: String, rows: List<View>, empty: String) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(0, dp(6), 0, dp(6))
        }
        if (rows.isEmpty()) box.addView(TextView(this).apply {
            text = empty; textSize = 16f; setPadding(dp(20), dp(20), dp(20), dp(20)); gravity = Gravity.CENTER
        })
        rows.forEach { box.addView(it) }
        val sv = ScrollView(this).apply { addView(box) }
        AlertDialog.Builder(this).setTitle(title).setView(sv).setPositiveButton("قفل", null).show()
    }

    private fun showWaDetails() {
        val s = WaListener.stats()
        if (s == null) { showListenerHelp(); return }
        val rows = mutableListOf<View>()
        s.chatList.forEach { ch ->
            rows += listRow(ch.title, "${ch.lastText}\n${ago(ch.time)}", ch.count.toString()) {
                try {
                    val pi = ch.open
                    if (pi == null) openWhatsApp() else {
                        val opts = if (Build.VERSION.SDK_INT >= 34) android.app.ActivityOptions.makeBasic()
                            .setPendingIntentBackgroundActivityStartMode(
                                android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                            ).toBundle() else null
                        pi.send(this, 0, null, null, null, null, opts)
                    }
                } catch (_: Exception) {
                    openWhatsApp()
                }
            }
        }
        if (s.others.isNotEmpty()) {
            rows += TextView(this).apply {
                text = "🔔 إشعارات تانية"; textSize = 16f; setTextColor(accent); setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(16), dp(16), dp(16), dp(4))
            }
            s.others.entries.sortedByDescending { it.value }.forEach { rows += listRow(it.key, "", it.value.toString(), null) }
        }
        showList("💬 محادثات مستنية رد", rows, "مفيش رسايل مستنية رد 👌")
    }

    private fun showHistory() {
        val rows = Usage.history(this, 7).map { d ->
            val ok = d.usageSec <= d.targetMin * 60L
            val isToday = d.day == Usage.dayKey()
            val mark = if (isToday) "⏳" else if (d.usageSec == 0L) "—" else if (ok) "✅" else "❌"
            val ext = if (d.ext > 0) " • مددت ${d.ext} مرة (${d.extMin} د)" else ""
            listRow(
                (if (isToday) "النهارده" else d.label),
                "استخدام ${Usage.dur(d.usageSec)} من هدف ${Usage.dur(d.targetMin * 60L)}$ext",
                mark, null
            )
        }
        showList("📊 آخر 7 أيام", rows, "")
    }

    private fun openWhatsApp() {
        val i = packageManager.getLaunchIntentForPackage("com.whatsapp")
            ?: packageManager.getLaunchIntentForPackage("com.whatsapp.w4b")
        if (i != null) startActivity(i)
    }

    private fun showCallDetails() {
        val calls = Calls.unreturned(this)
        if (calls == null) {
            requestPermissions(arrayOf(Manifest.permission.READ_CALL_LOG), 3); return
        }
        val rows = calls.map { c ->
            val numLine = if (c.name != c.number && c.number.isNotEmpty()) "${c.number} • " else ""
            listRow(c.name, numLine + ago(c.time) + "  (اضغط للاتصال)", if (c.count > 1) "×${c.count}" else "") {
                if (c.number.isNotEmpty())
                    startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${c.number}")))
            }
        }
        showList("📞 مكالمات فايتة لسه مارجعتش عليها", rows, "مفيش مكالمات فايتة آخر 24 ساعة 👌")
    }

    private fun refreshPerms() {
        if (::permWarn.isInitialized)
            permWarn.visibility = if (statusViews.all { it.second() }) View.GONE else View.VISIBLE
        for ((chip, check) in statusViews) {
            val ok = check()
            chip.text = if (ok) "مفعّل" else "فعّل"
            chip.setTextColor(if (ok) c("#166534") else c("#B91C1C"))
            chip.background = round(if (ok) c("#DCFCE7") else c("#FEE2E2"), 12)
        }
    }

    private fun permRow(g: LinearLayout, icon: String, bg: Int, title: String, sub: String, check: () -> Boolean, action: () -> Unit) {
        val chip = tv("", 13f, TXT, true).apply { setPadding(dp(12), dp(5), dp(12), dp(5)) }
        statusViews += chip to check
        addRow(g, icon, bg, title, sub, chip) { if (!check()) action() }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshPerms()
        WaListener.instance?.registerCalls()
        ui.postDelayed({ runWizard() }, 400)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}

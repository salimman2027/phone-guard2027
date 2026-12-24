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
    private lateinit var mainScroll: ScrollView
    private lateinit var settingsScroll: ScrollView
    private lateinit var permWarn: TextView
    private var inSettings = false
    private lateinit var card: LinearLayout
    private lateinit var modeText: TextView
    private lateinit var timerText: TextView
    private lateinit var subText: TextView
    private lateinit var waNum: TextView
    private lateinit var waSub: TextView
    private lateinit var callNum: TextView
    private lateinit var callSub: TextView
    private lateinit var useNum: TextView
    private lateinit var useSub: TextView
    private lateinit var extInfo: TextView
    private lateinit var bankBtn: Button
    private lateinit var powerSwitch: Switch
    private lateinit var ringBox: CheckBox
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
            if (tick++ % 5 == 0) renderCards()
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
        if (prefs.enabled) Scheduler.scheduleReport(this)
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        refreshPerms()
        WaListener.instance?.registerCalls()
        Status.update(this)
        if (::ringBox.isInitialized && ringBox.isChecked != prefs.ringEnabled) ringBox.isChecked = prefs.ringEnabled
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
            Status.Mode.DONE -> Quad(
                "#7C2D12", "🎯 خلصت وقتك النهارده", Usage.dur(Usage.todaySec(this)),
                "عديت هدفك، فمفيش تنبيهات «وقت الموبايل» تاني لحد بكرة"
            )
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
        val mainRoot = page()
        mainScroll = ScrollView(this).apply { addView(mainRoot) }
        root = mainRoot

        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(this).apply {
            text = "⏰ حارس الموبايل"
            textSize = 24f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(accent)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(TextView(this).apply {
            text = "⚙️"
            textSize = 30f
            setPadding(dp(12), dp(4), dp(12), dp(4))
            isClickable = true
            setOnClickListener { showSettings(true) }
        })
        root.addView(header)

        permWarn = TextView(this).apply {
            text = "⚠️ فيه صلاحيات ناقصة — اضغط هنا تكمّلها"
            textSize = 15f
            setTextColor(Color.parseColor("#B91C1C"))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(Color.parseColor("#FEE2E2")) }
            setOnClickListener { showSettings(true) }
            visibility = View.GONE
        }
        root.addView(permWarn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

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

        // كارت الواتس وكارت المكالمات
        val wa = bigCard("#128C7E", "💬 رسايل الواتس") { showWaDetails() }
        waNum = wa.second; waSub = wa.third
        root.addView(wa.first, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        val cl = bigCard("#B91C1C", "📞 مكالمات فايتة") { showCallDetails() }
        callNum = cl.second; callSub = cl.third
        root.addView(cl.first, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        val us = bigCard("#6D28D9", "📱 استخدامك النهارده") { showHistory() }
        useNum = us.second; useSub = us.third
        root.addView(us.first, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        // الرصيد القديم
        bankBtn = Button(this).apply {
            textSize = 17f; isAllCaps = false
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(Color.parseColor("#CA8A04")) }
            visibility = View.GONE
            setOnClickListener {
                val m = Bank.minutes(this@MainActivity)
                Bank.use(applicationContext)
                renderStatus(); renderCards()
                Toast.makeText(this@MainActivity, "اتضاف $m دقيقة من رصيدك 💰", Toast.LENGTH_SHORT).show()
            }
        }
        root.addView(bankBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        // التمديد
        root.addView(TextView(this).apply {
            text = "⏱️ محتاج وقت زيادة؟ (بيتحسب عليك)"
            textSize = 16f; setTextColor(accent); setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(16), 0, dp(4))
        })
        val extRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (m in listOf(10, 15, 30)) {
            extRow.addView(Button(this).apply {
                text = "+$m د"; textSize = 17f; isAllCaps = false
                setOnClickListener {
                    Alerts.extend(applicationContext, m)
                    renderStatus(); renderCards()
                    Toast.makeText(this@MainActivity, "اتمدد $m دقيقة ⏱️", Toast.LENGTH_SHORT).show()
                }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(extRow)
        extInfo = TextView(this).apply { textSize = 14f; setTextColor(Color.DKGRAY); gravity = Gravity.CENTER }
        root.addView(extInfo)

        powerSwitch = Switch(this).apply {
            text = "تشغيل الحارس"
            textSize = 18f
            isChecked = prefs.enabled
            setPadding(0, dp(14), 0, dp(6))
            setOnCheckedChangeListener { _, on ->
                if (on == prefs.enabled) return@setOnCheckedChangeListener
                prefs.enabled = on
                if (on) { Scheduler.scheduleNextHourly(this@MainActivity); Scheduler.scheduleReport(this@MainActivity) }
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

        // ===== شاشة الإعدادات =====
        val setRoot = page()
        settingsScroll = ScrollView(this).apply { addView(setRoot) }
        root = setRoot
        val sh = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        sh.addView(TextView(this).apply {
            text = "→"
            textSize = 28f
            setPadding(dp(4), dp(4), dp(16), dp(4))
            isClickable = true
            setOnClickListener { showSettings(false) }
        })
        sh.addView(TextView(this).apply {
            text = "⚙️ الإعدادات"
            textSize = 24f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(accent)
        })
        root.addView(sh)

        section("الصلاحيات (اضغط على اللي عليه ❌)")
        permRow("الإشعارات", ::hasNotifPerm) {
            if (Build.VERSION.SDK_INT >= 33 && "notif2" !in asked) {
                asked += "notif2"; requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            } else openAppInfo()
        }
        permRow("قراءة إشعارات الواتس (لعد الرسايل)", ::hasListener) { showListenerHelp() }
        permRow("سجل المكالمات (للمكالمات الفايتة)", { Calls.has(this) }) {
            if ("calllog2" !in asked) {
                asked += "calllog2"; requestPermissions(arrayOf(Manifest.permission.READ_CALL_LOG), 3)
            } else openAppInfo()
        }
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
        row.addView(picker(0, 23, prefs.toHour) {
            prefs.toHour = it; Status.update(this); if (prefs.enabled) Scheduler.scheduleReport(this)
        })
        root.addView(row)

        root.addView(note("🔊 تنبيه الساعة يرن بصوت في الفترة دي بس، وباقي الوقت يبقى اهتزاز وإشعار من غير صوت:"))
        val rowS = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        rowS.addView(label("الصوت من"))
        rowS.addView(picker(0, 23, prefs.soundFrom) { prefs.soundFrom = it })
        rowS.addView(label("  لحد الساعة"))
        rowS.addView(picker(0, 23, prefs.soundTo) { prefs.soundTo = it })
        root.addView(rowS)

        root.addView(note("🎯 هدفك اليومي (أقصى وقت استخدام في اليوم). آخر اليوم هيجيلك تقرير: حققته ولا لأ."))
        val tgtValues = (2..40).map { it * 15 }   // من 30 دقيقة لـ 10 ساعات
        val rowT = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        rowT.addView(label("الهدف"))
        rowT.addView(NumberPicker(this).apply {
            minValue = 0; maxValue = tgtValues.size - 1
            displayedValues = tgtValues.map { Usage.dur(it * 60L) }.toTypedArray()
            value = tgtValues.indexOfFirst { it >= Usage.target(this@MainActivity) }.coerceAtLeast(0)
            setOnValueChangedListener { _, _, v -> Usage.setTarget(this@MainActivity, tgtValues[v]) }
        })
        rowT.addView(label("في اليوم"))
        root.addView(rowT)

        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        row2.addView(label("مدة الاستخدام"))
        row2.addView(picker(5, 60, prefs.sessionMinutes) { prefs.sessionMinutes = it })
        row2.addView(label("دقيقة"))
        root.addView(row2)

        // المكالمات
        section("المكالمات")
        ringBox = CheckBox(this).apply {
            text = "رنة مميزة (مرة واحدة) للمكالمات لما الموبايل صامت أو فيبريشن"
            isChecked = prefs.ringEnabled
            setOnCheckedChangeListener { _, c -> prefs.ringEnabled = c; RingTile.refresh(this@MainActivity) }
        }
        root.addView(ringBox)
        root.addView(note("🔕 زرار الباور أو الصوت بيسكّتها. ولو في اجتماع: شغّل «عدم الإزعاج» أو اقفلها من زرار «الرنة المميزة» في القائمة اللي بتنزل من فوق (ضيفه من ✏️ تعديل الأزرار)."))
        root.addView(CheckBox(this).apply {
            text = "شغّل الرنة المميزة دايماً (حتى والصوت شغال)"
            isChecked = prefs.ringAlways
            setOnCheckedChangeListener { _, c -> prefs.ringAlways = c }
        })

        // تجربة
        section("جرّب الأصوات")
        root.addView(button("🔔 صوت تنبيه الساعة") { Alerts.hourly(applicationContext, test = true) {} })
        root.addView(button("⛔ اهتزاز «سيب الموبايل»") { Alerts.end(applicationContext, test = true) {} })
        root.addView(button("📞 الرنة المميزة") { RingPlayer.test(applicationContext) })
        root.addView(note("🗣️ تنبيه «اترك الموبايل» بيتقال بصوت عربي. لو سمعت نغمة بدل الكلام، نزّل اللغة العربية من: الإعدادات ← الإدارة العامة ← تحويل النص إلى كلام."))

        root = mainRoot
        setContentView(mainScroll)
    }

    private fun page() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(24), dp(18), dp(40))
        layoutDirection = View.LAYOUT_DIRECTION_RTL
    }

    private fun showSettings(on: Boolean) {
        inSettings = on
        refreshPerms()
        setContentView(if (on) settingsScroll else mainScroll)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (inSettings) showSettings(false) else super.onBackPressed()
    }

    // ---------- الكروت الكبيرة ----------
    private fun bigCard(color: String, title: String, onClick: () -> Unit): Triple<LinearLayout, TextView, TextView> {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(20), dp(16), dp(16))
            background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(Color.parseColor(color)) }
            isClickable = true
            setOnClickListener { onClick() }
        }
        c.addView(TextView(this).apply {
            text = title; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
        })
        val num = TextView(this).apply {
            text = "…"; textSize = 64f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
        }
        val sub = TextView(this).apply { textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER }
        c.addView(num); c.addView(sub)
        c.addView(TextView(this).apply {
            text = "اضغط للتفاصيل ‹"; textSize = 13f; setTextColor(Color.parseColor("#E5E7EB"))
            gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0)
        })
        return Triple(c, num, sub)
    }

    private fun renderCards() {
        val used = Usage.todaySec(this)
        val tgt = Usage.target(this) * 60L
        useNum.text = Usage.dur(used)
        useSub.text = if (used <= tgt) "من هدف ${Usage.dur(tgt)} — فاضل ${Usage.dur(tgt - used)}"
        else "عديت الهدف (${Usage.dur(tgt)}) بـ ${Usage.dur(used - tgt)} ❌"
        if (WaListener.instance == null) useSub.text = "فعّل «قراءة الإشعارات» علشان أحسب وقت الاستخدام"
        val bm = Bank.minutes(this)
        bankBtn.visibility = if (bm > 0) View.VISIBLE else View.GONE
        bankBtn.text = "💰 ليك $bm دقيقة قديمة — اضغط تستخدمهم"
        val (ext, extMin) = Usage.extToday(this)
        extInfo.text = if (ext == 0) "ما مددتش ولا مرة النهارده 👌" else "مددت النهارده $ext مرة ($extMin دقيقة)"
        val s = WaListener.stats()
        if (s == null) {
            waNum.text = "؟"; waSub.text = "فعّل «قراءة الإشعارات» علشان أعد الرسايل"
        } else {
            waNum.text = s.messages.toString()
            waSub.text = if (s.messages == 0) "مفيش رسايل مستنية رد 👌"
            else "رسالة من ${s.chats} محادثة لسه مارديتش عليها"
        }
        val calls = Calls.unreturned(this)
        if (calls == null) {
            callNum.text = "؟"; callSub.text = "اسمح بـ«سجل المكالمات» علشان أعد المكالمات الفايتة"
        } else {
            val total = calls.sumOf { it.count }
            callNum.text = total.toString()
            callSub.text = if (total == 0) "مفيش مكالمات فايتة آخر 24 ساعة 👌"
            else "مكالمة فايتة من ${calls.size} شخص لسه مارجعتلهمش"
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

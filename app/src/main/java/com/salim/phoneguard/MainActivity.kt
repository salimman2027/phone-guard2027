package com.salim.phoneguard

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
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
    private val statusViews = mutableListOf<Pair<TextView, () -> Boolean>>()
    private val accent = Color.parseColor("#0F766E")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        Alerts.ensureChannel(this)
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        refresh()
        WaListener.instance?.registerCalls()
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

    // ---------- الواجهة ----------
    private fun buildUi() {
        val scroll = ScrollView(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(40))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        scroll.addView(root)
        setContentView(scroll)

        root.addView(TextView(this).apply {
            text = "⏰ حارس الموبايل"
            textSize = 26f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(accent)
        })
        root.addView(note("كل ساعة: صوت واهتزاز حتى والموبايل صامت + عدد رسايل الواتس، وبعدها وقت محدد للاستخدام وتنبيه إنك تسيب الجهاز."))

        // التشغيل
        section("التشغيل")
        val sw = Switch(this).apply {
            text = "تشغيل الحارس"
            textSize = 18f
            isChecked = prefs.enabled
            setOnCheckedChangeListener { _, on ->
                prefs.enabled = on
                if (on) {
                    Scheduler.scheduleNextHourly(this@MainActivity)
                    toast("اشتغل ✅ أول تنبيه على رأس الساعة الجاية")
                } else {
                    Scheduler.cancelAll(this@MainActivity)
                    toast("اتقفل")
                }
            }
        }
        root.addView(sw)

        // الصلاحيات
        section("الصلاحيات المطلوبة (اضغط على اللي عليه ❌)")
        permRow("الإشعارات", ::hasNotifPerm) {
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        permRow("قراءة إشعارات الواتس (لعد الرسايل)", ::hasListener) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            toast("فعّل «حارس الموبايل» من القائمة")
        }
        permRow("حالة المكالمات (للرنة المميزة)", ::hasPhonePerm) {
            requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), 2)
        }
        permRow("التنبيه في الوقت بالظبط", { Scheduler.canExact(this) }) {
            if (Build.VERSION.SDK_INT >= 31) {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            }
        }
        permRow("استثناء من توفير البطارية", ::ignoringBattery) {
            try {
                @Suppress("BatteryLife")
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
        root.addView(note("💡 على شاومي/أوبو/ريلمي/فيفو: من إعدادات التطبيق فعّل «التشغيل التلقائي Autostart» وخلي البطارية «بلا قيود»، وإلا الموبايل ممكن يقفل التطبيق."))

        // المواعيد
        section("المواعيد")
        root.addView(note("التنبيه بيشتغل على رأس كل ساعة في الفترة دي بس (علشان ما يصحيكش وانت نايم):"))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        row.addView(label("من الساعة"))
        row.addView(picker(0, 23, prefs.fromHour) { prefs.fromHour = it })
        row.addView(label("  لحد الساعة"))
        row.addView(picker(0, 23, prefs.toHour) { prefs.toHour = it })
        root.addView(row)

        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        row2.addView(label("مدة الاستخدام المسموحة"))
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
        section("جرّب")
        root.addView(button("🔔 جرّب تنبيه الساعة") {
            Alerts.hourly(applicationContext) {}
            Scheduler.cancelAll(this); if (prefs.enabled) Scheduler.scheduleNextHourly(this)
        })
        root.addView(button("⛔ جرّب تنبيه «سيب الموبايل»") { Alerts.end(applicationContext) {} })
        root.addView(button("📞 جرّب الرنة المميزة") { RingPlayer.test(applicationContext) })
        root.addView(button("💬 عدّ رسايل الواتس دلوقتي") { toast(Alerts.whatsappLine()) })
    }

    private fun refresh() {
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
        refresh()
        WaListener.instance?.registerCalls()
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

    private fun toast(t: String) = Handler(Looper.getMainLooper()).post {
        Toast.makeText(this, t, Toast.LENGTH_LONG).show()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}

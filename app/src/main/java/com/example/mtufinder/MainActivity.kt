package com.example.mtufinder

import android.os.Bundle
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.*

/*
 * build.gradle (app) dependencies:
 *   implementation("androidx.appcompat:appcompat:1.7.0")
 *   implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
 *
 * AndroidManifest.xml:
 *   <uses-permission android:name="android.permission.INTERNET"/>
 *   Theme must be an AppCompat theme (e.g. Theme.AppCompat.DayNight.DarkActionBar)
 */
class MainActivity : AppCompatActivity() {

    private lateinit var hostInput: EditText
    private lateinit var startBtn: Button
    private lateinit var logView: TextView
    private lateinit var resultView: TextView
    private var job: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 60, 40, 40)
        }
        hostInput = EditText(this).apply {
            setText("8.8.8.8")
            hint = "Host (مثال: 8.8.8.8 أو 1.1.1.1)"
        }
        startBtn = Button(this).apply { text = "ابدأ الفحص التلقائي" }
        resultView = TextView(this).apply {
            textSize = 22f
            gravity = Gravity.CENTER
            setPadding(0, 30, 0, 30)
        }
        logView = TextView(this).apply { textSize = 14f }
        val scroll = ScrollView(this).apply { addView(logView) }

        root.addView(hostInput)
        root.addView(startBtn)
        root.addView(resultView)
        root.addView(scroll)
        setContentView(root)

        startBtn.setOnClickListener { if (job?.isActive == true) stop() else start() }
    }

    private fun stop() {
        job?.cancel()
        startBtn.text = "ابدأ الفحص التلقائي"
    }

    private fun start() {
        val host = hostInput.text.toString().trim().ifEmpty { "8.8.8.8" }
        logView.text = ""
        resultView.text = "جاري الفحص..."
        startBtn.text = "إيقاف"

        job = CoroutineScope(Dispatchers.Main).launch {
            val best = withContext(Dispatchers.IO) { findBestMtu(host) }
            resultView.text = if (best > 0) "أفضل MTU = $best" else "فشل الفحص (تأكد من الاتصال)"
            startBtn.text = "ابدأ الفحص التلقائي"
        }
    }

    // ICMP header 8 + IP header 20 = 28 bytes overhead
    private suspend fun findBestMtu(host: String): Int {
        // sanity check: normal ping must work
        if (!ping(host, 32, dontFragment = false)) {
            log("لا يوجد رد من $host حتى بدون DF")
            return -1
        }

        var lo = 500          // payload known/assumed to pass
        var hi = 1472         // max payload for MTU 1500
        if (!ping(host, hi, true)) {
            // binary search for the largest payload that passes
            log("1500 لا يمرّ، بدء البحث الثنائي...")
            while (lo < hi) {
                val mid = (lo + hi + 1) / 2
                val ok = ping(host, mid, true)
                log("payload=$mid → MTU=${mid + 28} : ${if (ok) "OK" else "FAIL"}")
                if (ok) lo = mid else hi = mid - 1
                currentCoroutineContext().ensureActive()
            }
            // confirm twice to avoid a lucky/unlucky single ping
            val confirmed = ping(host, lo, true) && ping(host, lo, true)
            log("تأكيد النتيجة: ${if (confirmed) "ناجح" else "غير ثابت — أعد الفحص"}")
            return lo + 28
        }
        log("1500 يمرّ مباشرة ✔")
        return 1500
    }

    private fun ping(host: String, payload: Int, dontFragment: Boolean): Boolean {
        val cmd = mutableListOf("ping", "-c", "2", "-W", "2", "-s", payload.toString())
        if (dontFragment) { cmd.add("-M"); cmd.add("do") }
        cmd.add(host)
        return try {
            val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            val code = p.waitFor()
            code == 0 && out.contains("bytes from") && !out.contains("frag", ignoreCase = true)
        } catch (e: Exception) {
            false
        }
    }

    private suspend fun log(msg: String) = withContext(Dispatchers.Main) {
        logView.append(msg + "\n")
    }
}

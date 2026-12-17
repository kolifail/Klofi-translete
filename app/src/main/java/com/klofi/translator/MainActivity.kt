package com.klofi.translator

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private var tts: TextToSpeech? = null
    private var lastSrc = ""
    private var lastOut = ""

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun copy(s: String) {
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("klofi", s))
        toast("Copy ho gaya")
    }
    private fun overlayOk() = Settings.canDrawOverlays(this)
    private fun accessOk(): Boolean {
        val s = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        return s.contains("$packageName/$packageName.ScreenReaderService")
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Store.init(this)
        setContentView(R.layout.activity_main)

        if (Build.VERSION.SDK_INT >= 33) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 5)
        }
        tts = TextToSpeech(this) { st ->
            if (st == TextToSpeech.SUCCESS) {
                val r = tts?.setLanguage(Locale("ur", "PK"))
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED)
                    tts?.setLanguage(Locale.ENGLISH)
            }
        }

        findViewById<Button>(R.id.btnOverlay).setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        findViewById<Button>(R.id.btnAccess).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            toast("klofi Translator dhoondo aur ON karo")
        }
        findViewById<Button>(R.id.btnStart).setOnClickListener {
            if (!overlayOk()) { toast("Pehle Display over other apps allow karo"); return@setOnClickListener }
            if (!accessOk()) { toast("Pehle Accessibility ON karo"); return@setOnClickListener }
            ContextCompat.startForegroundService(this, Intent(this, BubbleService::class.java))
            toast("Bubble start - ab kisi bhi app mein jao")
        }
        findViewById<Button>(R.id.btnStop).setOnClickListener {
            stopService(Intent(this, BubbleService::class.java)); toast("Bubble band")
        }
        findViewById<Button>(R.id.btnClipboard).setOnClickListener {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            val t = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString() ?: ""
            if (t.isBlank()) toast("Clipboard khali") else findViewById<EditText>(R.id.etInput).setText(t)
        }
        findViewById<Button>(R.id.btnTranslate).setOnClickListener { doTranslate() }
        findViewById<Button>(R.id.btnCopy).setOnClickListener { if (lastOut.isNotBlank()) copy(lastOut) }
        findViewById<Button>(R.id.btnSpeak).setOnClickListener {
            if (lastOut.isNotBlank()) tts?.speak(lastOut, TextToSpeech.QUEUE_FLUSH, null, "m")
        }
        findViewById<Button>(R.id.btnShare).setOnClickListener {
            if (lastOut.isBlank()) return@setOnClickListener
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, lastOut), "Share"))
        }
        findViewById<Button>(R.id.btnLearnSave).setOnClickListener {
            val v = findViewById<EditText>(R.id.etLearn).text.toString().trim()
            if (lastSrc.isBlank() || v.isBlank()) { toast("Pehle translate karo"); return@setOnClickListener }
            Store.putLearn(lastSrc, v); lastOut = v
            findViewById<TextView>(R.id.tvOutput).text = v
            refreshCounts(); toast("Sikha diya - ab hamesha yahi aayega")
        }

        val sbSize = findViewById<SeekBar>(R.id.sbSize)
        val sbAlpha = findViewById<SeekBar>(R.id.sbAlpha)
        sbSize.progress = Store.bubbleSize - 42
        sbAlpha.progress = Store.bubbleAlpha - 35
        findViewById<TextView>(R.id.tvSize).text = "Size: ${Store.bubbleSize}dp"
        findViewById<TextView>(R.id.tvAlpha).text = "Opacity: ${Store.bubbleAlpha}%"
        sbSize.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                Store.bubbleSize = p + 42
                findViewById<TextView>(R.id.tvSize).text = "Size: ${p + 42}dp"
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) { toast("Bubble STOP karke START karo") }
        })
        sbAlpha.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                Store.bubbleAlpha = p + 35
                findViewById<TextView>(R.id.tvAlpha).text = "Opacity: ${p + 35}%"
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        bindCheck(R.id.cbSnap, Store.snap) { Store.snap = it }
        bindCheck(R.id.cbAutoCopy, Store.autoCopy) { Store.autoCopy = it }
        bindCheck(R.id.cbOrig, Store.showOriginal) { Store.showOriginal = it }
        bindCheck(R.id.cbUrdu, Store.showUrdu) { Store.showUrdu = it }
        bindCheck(R.id.cbCaps, Store.caps) { Store.caps = it }

        val tones = listOf("Jaisa hai", "Aap (izzat)", "Tum (dosti)")
        val sp = findViewById<Spinner>(R.id.spTone)
        val ad = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, tones)
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        sp.adapter = ad
        sp.setSelection(when (Store.tone) { "aap" -> 1; "tum" -> 2; else -> 0 })
        sp.post { (sp.selectedView as? TextView)?.setTextColor(0xFFEEF2FF.toInt()) }
        sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(a: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                Store.tone = when (pos) { 1 -> "aap"; 2 -> "tum"; else -> "asis" }
                sp.post { (sp.selectedView as? TextView)?.setTextColor(0xFFEEF2FF.toInt()) }
            }
            override fun onNothingSelected(a: AdapterView<*>?) {}
        }

        findViewById<Button>(R.id.btnGlossAdd).setOnClickListener {
            val a = findViewById<EditText>(R.id.etGA).text.toString().trim()
            val b2 = findViewById<EditText>(R.id.etGB).text.toString().trim()
            if (a.isBlank() || b2.isBlank()) { toast("Dono khaane bharo"); return@setOnClickListener }
            Store.addGloss(a, b2)
            findViewById<EditText>(R.id.etGA).setText(""); findViewById<EditText>(R.id.etGB).setText("")
            renderGloss(); toast("Term add ho gaya")
        }
        findViewById<Button>(R.id.btnHistClear).setOnClickListener { Store.clearHistory(); renderHist(); refreshCounts() }
        findViewById<Button>(R.id.btnBackup).setOnClickListener { copy(Store.backup()); toast("Backup clipboard mein") }
        findViewById<Button>(R.id.btnRestore).setOnClickListener {
            val t = (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                .primaryClip?.getItemAt(0)?.coerceToText(this)?.toString() ?: ""
            if (Store.restore(t)) { renderAll(); toast("Restore ho gaya") } else toast("JSON ghalat hai")
        }
        findViewById<Button>(R.id.btnCacheClear).setOnClickListener { Store.clearCache(); refreshCounts(); toast("Cache clear") }

        intent?.getStringExtra("learn_src")?.let { handleLearn(it, intent.getStringExtra("learn_out") ?: "") }
        renderAll()
    }

    private fun bindCheck(id: Int, init: Boolean, set: (Boolean) -> Unit) {
        val c = findViewById<CheckBox>(id); c.isChecked = init
        c.setOnCheckedChangeListener { _, v -> set(v) }
    }
    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        i.getStringExtra("learn_src")?.let { handleLearn(it, i.getStringExtra("learn_out") ?: "") }
    }
    private fun handleLearn(src: String, out: String) {
        lastSrc = src; lastOut = out
        findViewById<TextView>(R.id.tvLearnSrc).text = "Asal:\n$src"
        findViewById<EditText>(R.id.etLearn).setText(out)
        findViewById<TextView>(R.id.tvOutput).text = out
    }
    private fun doTranslate() {
        val t = findViewById<EditText>(R.id.etInput).text.toString().trim()
        if (t.isBlank()) { toast("Text likho"); return }
        lastSrc = t
        findViewById<TextView>(R.id.tvMeta).text = "Translate ho raha hai..."
        findViewById<Button>(R.id.btnTranslate).isEnabled = false
        lifecycleScope.launch {
            val r = Translator.translate(t)
            findViewById<Button>(R.id.btnTranslate).isEnabled = true
            if (!r.ok) {
                findViewById<TextView>(R.id.tvMeta).text = "FAIL: ${r.error}"
                findViewById<TextView>(R.id.tvOutput).text = ""
                return@launch
            }
            lastOut = r.roman
            findViewById<TextView>(R.id.tvOutput).text = r.roman
            findViewById<TextView>(R.id.tvMeta).text = "${r.emotion} | ${r.engine}\n${r.verify?.text() ?: ""}"
            findViewById<TextView>(R.id.tvLearnSrc).text = "Asal:\n$t"
            findViewById<EditText>(R.id.etLearn).setText(r.roman)
            if (Store.autoCopy) copy(r.roman)
            renderHist(); refreshCounts()
        }
    }
    override fun onResume() { super.onResume(); refreshStatus() }
    private fun refreshStatus() {
        findViewById<TextView>(R.id.tvStatus).text =
            "Overlay: ${if (overlayOk()) "ON" else "OFF"}\n" +
            "Accessibility: ${if (accessOk()) "ON" else "OFF"}\n" +
            "Reader: ${if (ScreenReaderService.instance != null) "ready" else "off"}"
    }
    private fun refreshCounts() {
        findViewById<TextView>(R.id.tvLearnCount).text =
            "Sikhe hue: ${Store.learn().length()} | Cache: ${Store.cache().length()} | History: ${Store.history().length()}"
    }
    private fun renderGloss() {
        val box = findViewById<LinearLayout>(R.id.glossList); box.removeAllViews()
        val a = Store.glossary()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val row = LinearLayout(this); row.orientation = LinearLayout.HORIZONTAL
            val tv = TextView(this)
            tv.text = "${o.optString("a")} -> ${o.optString("b")}"
            tv.setTextColor(0xFFEEF2FF.toInt()); tv.textSize = 13f
            tv.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            val del = Button(this); del.text = "X"
            del.setOnClickListener { Store.delGloss(i); renderGloss() }
            row.addView(tv); row.addView(del); box.addView(row)
        }
    }
    private fun renderHist() {
        val box = findViewById<LinearLayout>(R.id.histList); box.removeAllViews()
        val a = Store.history()
        if (a.length() == 0) {
            val tv = TextView(this); tv.text = "Abhi koi history nahi."
            tv.setTextColor(0xFF93A0C4.toInt()); box.addView(tv); return
        }
        for (i in 0 until minOf(a.length(), 30)) {
            val o = a.getJSONObject(i)
            val row = LinearLayout(this); row.orientation = LinearLayout.VERTICAL
            row.setBackgroundResource(R.drawable.bg_card); row.setPadding(20, 16, 20, 16)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.bottomMargin = 10; row.layoutParams = lp
            val meta = TextView(this)
            meta.text = "${o.optString("emo")} | ${o.optString("engine")}"
            meta.setTextColor(0xFF2FE08A.toInt()); meta.textSize = 10f
            val out = TextView(this)
            out.text = o.optString("out").take(220)
            out.setTextColor(0xFFEEF2FF.toInt()); out.textSize = 14f
            val btns = LinearLayout(this); btns.orientation = LinearLayout.HORIZONTAL
            val use = Button(this); use.text = "Use"
            use.setOnClickListener {
                lastSrc = o.optString("src"); lastOut = o.optString("out")
                findViewById<EditText>(R.id.etInput).setText(lastSrc)
                findViewById<TextView>(R.id.tvOutput).text = lastOut
                findViewById<TextView>(R.id.tvLearnSrc).text = "Asal:\n$lastSrc"
                findViewById<EditText>(R.id.etLearn).setText(lastOut)
            }
            val cp = Button(this); cp.text = "Copy"
            cp.setOnClickListener { copy(o.optString("out")) }
            val del = Button(this); del.text = "Del"
            del.setOnClickListener { Store.delHistory(o.optString("id")); renderHist(); refreshCounts() }
            btns.addView(use); btns.addView(cp); btns.addView(del)
            row.addView(meta); row.addView(out); row.addView(btns); box.addView(row)
        }
    }
    private fun renderAll() { refreshStatus(); refreshCounts(); renderGloss(); renderHist() }
    override fun onDestroy() { tts?.shutdown(); super.onDestroy() }
}

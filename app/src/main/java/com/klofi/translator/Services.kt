package com.klofi.translator

import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

class ScreenReaderService : AccessibilityService() {
    companion object { var instance: ScreenReaderService? = null }
    override fun onServiceConnected() { super.onServiceConnected(); instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() { instance = null; super.onDestroy() }

    fun captureText(): String {
        val root = rootInActiveWindow ?: return ""
        val seen = LinkedHashSet<String>()
        walk(root, seen)
        return seen.joinToString("\n").trim()
    }
    private fun walk(n: AccessibilityNodeInfo?, seen: LinkedHashSet<String>) {
        if (n == null) return
        if (n.packageName?.toString() == packageName) return
        val t = (n.text?.toString() ?: n.contentDescription?.toString() ?: "").trim()
        if (t.isNotBlank() && t.length > 1) seen.add(t)
        for (i in 0 until n.childCount) walk(n.getChild(i), seen)
    }
}

class BubbleService : Service() {
    private lateinit var wm: WindowManager
    private var bubble: View? = null
    private var panel: View? = null
    private lateinit var bp: WindowManager.LayoutParams
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var tts: TextToSpeech? = null
    private var last: Translator.Result? = null
    private var lastSrc = ""
    private val CH = "klofi_bubble"

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun overlayType() =
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        notif()
        addBubble()
        tts = TextToSpeech(this) { st ->
            if (st == TextToSpeech.SUCCESS) {
                val r = tts?.setLanguage(Locale("ur", "PK"))
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED)
                    tts?.setLanguage(Locale.ENGLISH)
            }
        }
    }
    private fun notif() {
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CH, "klofi bubble", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
        val stop = PendingIntent.getService(this, 1,
            Intent(this, BubbleService::class.java).setAction("STOP"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(this, 2,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(this, CH)
            .setSmallIcon(android.R.drawable.ic_menu_sort_by_size)
            .setContentTitle("klofi bubble on")
            .setContentText("Bubble tap karo to screen text Roman Urdu")
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Band", stop)
            .setContentIntent(open).build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, 7, n, type)
    }
    private fun addBubble() {
        val size = dp(Store.bubbleSize)
        val root = FrameLayout(this)
        val ring = View(this)
        val gd = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF22E8FF.toInt(), 0xFF7C5CFF.toInt(), 0xFFFF3D9A.toInt()))
        gd.shape = GradientDrawable.OVAL
        ring.background = gd
        root.addView(ring, FrameLayout.LayoutParams(size, size))
        val face = TextView(this)
        face.text = "k"; face.gravity = Gravity.CENTER
        face.setTextColor(0xFF22E8FF.toInt()); face.textSize = (Store.bubbleSize / 3.4f)
        val fd = GradientDrawable(); fd.shape = GradientDrawable.OVAL; fd.setColor(0xF20A0E1C.toInt())
        face.background = fd
        val fl = FrameLayout.LayoutParams(size - dp(6), size - dp(6)); fl.gravity = Gravity.CENTER
        root.addView(face, fl)
        root.alpha = Store.bubbleAlpha / 100f

        val sw = resources.displayMetrics.widthPixels
        bp = WindowManager.LayoutParams(size, size, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT)
        bp.gravity = Gravity.TOP or Gravity.START
        bp.x = if (Store.side == "right") sw - size - dp(6) else dp(6)
        bp.y = Store.bubbleY

        var sx = 0; var sy = 0; var tx = 0f; var ty = 0f; var moved = false; var down = 0L
        root.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = bp.x; sy = bp.y; tx = e.rawX; ty = e.rawY
                    moved = false; down = System.currentTimeMillis(); v.alpha = 1f
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - tx).toInt(); val dy = (e.rawY - ty).toInt()
                    if (abs(dx) > 8 || abs(dy) > 8) moved = true
                    bp.x = sx + dx; bp.y = sy + dy
                    try { wm.updateViewLayout(v, bp) } catch (ex: Exception) {}
                }
                MotionEvent.ACTION_UP -> {
                    v.alpha = Store.bubbleAlpha / 100f
                    if (!moved && System.currentTimeMillis() - down < 400) onTap()
                    else {
                        if (Store.snap) {
                            val right = bp.x + size / 2 > sw / 2
                            bp.x = if (right) sw - size - dp(6) else dp(6)
                            Store.side = if (right) "right" else "left"
                            try { wm.updateViewLayout(v, bp) } catch (ex: Exception) {}
                        }
                        Store.bubbleY = bp.y
                    }
                }
            }
            true
        }
        wm.addView(root, bp)
        bubble = root
    }
    private fun onTap() {
        val svc = ScreenReaderService.instance
        if (svc == null) {
            toast("Accessibility ON karo (app se)")
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val text = svc.captureText()
        if (text.isBlank()) { toast("Is screen par text nahi mila"); return }
        lastSrc = text
        showPanel(null, "Translate ho raha hai...")
        scope.launch {
            val r = Translator.translate(text)
            last = r
            showPanel(r, if (r.ok) "OK - ${r.engine}" else "FAIL")
            if (r.ok && Store.autoCopy) copy(r.roman)
            if (!r.ok) toast(r.error)
        }
    }
    private fun copy(s: String) {
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("klofi", s))
        toast("Copy ho gaya")
    }
    private fun showPanel(r: Translator.Result?, status: String) {
        removePanel()
        val v = LayoutInflater.from(this).inflate(R.layout.panel_overlay, null)
        val sw = resources.displayMetrics.widthPixels
        val w = minOf(dp(430), sw - dp(20))
        val lp = WindowManager.LayoutParams(w, WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        lp.y = dp(14)

        v.findViewById<TextView>(R.id.tvPanelStatus).text = status
        val out = v.findViewById<TextView>(R.id.tvPanelOut)
        val ur = v.findViewById<TextView>(R.id.tvPanelUrdu)
        val og = v.findViewById<TextView>(R.id.tvPanelOrig)
        val em = v.findViewById<TextView>(R.id.tvPanelEmotion)
        val vf = v.findViewById<TextView>(R.id.tvPanelVerify)

        if (r == null) { out.text = "..."; em.text = ""; vf.text = ""; og.text = "" }
        else if (!r.ok) { out.text = r.error; em.text = ""; vf.text = ""; og.text = lastSrc }
        else {
            out.text = r.roman
            em.text = r.emotion + if (r.learned) "  |  sikha hua" else ""
            vf.text = r.verify?.text() ?: ""
            vf.setTextColor(if (r.verify?.allOk == true) 0xFF2FE08A.toInt() else 0xFFFFB020.toInt())
            ur.text = if (Store.showUrdu) r.urdu else ""
            ur.visibility = if (Store.showUrdu && r.urdu.isNotBlank()) View.VISIBLE else View.GONE
            og.text = if (Store.showOriginal) "Asal:\n$lastSrc" else ""
            og.visibility = if (Store.showOriginal) View.VISIBLE else View.GONE
        }
        v.findViewById<Button>(R.id.btnPanelCopy).setOnClickListener { last?.let { if (it.ok) copy(it.roman) } }
        v.findViewById<Button>(R.id.btnPanelSpeak).setOnClickListener {
            last?.let { if (it.ok) tts?.speak(it.roman, TextToSpeech.QUEUE_FLUSH, null, "k") }
        }
        v.findViewById<Button>(R.id.btnPanelLearn).setOnClickListener {
            last?.let {
                startActivity(Intent(this, MainActivity::class.java)
                    .putExtra("learn_src", lastSrc).putExtra("learn_out", it.roman)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        v.findViewById<Button>(R.id.btnPanelStop).setOnClickListener { stopSelf() }
        v.findViewById<Button>(R.id.btnPanelClose).setOnClickListener { removePanel() }
        wm.addView(v, lp)
        panel = v
    }
    private fun removePanel() {
        panel?.let { try { wm.removeView(it) } catch (e: Exception) {} }
        panel = null
    }
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == "STOP") stopSelf()
        return START_STICKY
    }
    override fun onDestroy() {
        removePanel()
        bubble?.let { try { wm.removeView(it) } catch (e: Exception) {} }
        bubble = null
        tts?.shutdown()
        scope.cancel()
        super.onDestroy()
    }
}

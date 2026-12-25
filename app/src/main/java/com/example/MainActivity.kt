package com.example

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.wesal.WesalAssetLoader
import com.example.wesal.WesalJsBridge
import com.example.wesal.WesalNotificationScheduler
import org.json.JSONTokener

/**
 * Native FrameLayout host for Wesal's offline WebView.
 * Using a direct native FrameLayout (instead of wrapping WebView inside Compose AndroidView)
 * eliminates hardware compositor black-screen issues on Android emulators and older GPUs,
 * while guaranteeing smooth inner scrolling, pinned bottom tabs, and exact WindowInsets handling.
 */
class MainActivity : ComponentActivity() {

    private val logTag = "WesalMain"
    private val mainHandler = Handler(Looper.getMainLooper())

    private var rootFrame: FrameLayout? = null
    private var webView: WebView? = null
    private var splashOverlay: View? = null

    private var pendingTargetView: String? = null
    private var isPageLoaded = false
    private var isSplashDismissed = false
    private var autoRequestedNotif = false

    private val requestNotificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            webView?.evaluateJavascript(
                "if(window.onNativeNotificationPermissionResult){window.onNativeNotificationPermissionResult($granted);}",
                null
            )
        }

    private val splashSafetyRunnable = Runnable {
        dismissSplash()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.parseColor("#0B0711")),
            navigationBarStyle = SystemBarStyle.dark(Color.parseColor("#0B0711"))
        )

        WesalNotificationScheduler.ensureChannels(this)
        pendingTargetView = intent?.getStringExtra(WesalNotificationScheduler.EXTRA_TARGET_VIEW)

        val root = FrameLayout(this).apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(Color.parseColor("#0B0711"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val wv = createConfiguredWebView()
        val splash = createSplashOverlay()

        root.addView(
            wv,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        root.addView(
            splash,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val bottom = maxOf(bars.bottom, ime.bottom)
            v.setPadding(bars.left, bars.top, bars.right, bottom)
            insets
        }

        setContentView(root)
        rootFrame = root
        webView = wv
        splashOverlay = splash

        // Safety fallback so the splash screen can never get stuck
        mainHandler.postDelayed(splashSafetyRunnable, 2800L)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleBackNavigation()
            }
        })

        wv.loadUrl(WesalAssetLoader.START_URL)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val target = intent.getStringExtra(WesalNotificationScheduler.EXTRA_TARGET_VIEW)
        if (!target.isNullOrBlank()) {
            pendingTargetView = target
            dispatchPendingTargetView()
        }
    }

    override fun onResume() {
        super.onResume()
        webView?.onResume()
        if (isPageLoaded) {
            val granted = WesalNotificationScheduler.hasNotificationPermission(this)
            webView?.evaluateJavascript(
                "if(window.onNativeNotificationStatusChanged){window.onNativeNotificationStatusChanged($granted);}",
                null
            )
        }
    }

    override fun onPause() {
        webView?.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        webView?.let { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.stopLoading()
            wv.destroy()
        }
        webView = null
        splashOverlay = null
        rootFrame = null
        super.onDestroy()
    }

    private fun dismissSplash() {
        if (isSplashDismissed) return
        isSplashDismissed = true
        mainHandler.removeCallbacks(splashSafetyRunnable)

        val splash = splashOverlay ?: return
        splash.animate()
            .alpha(0f)
            .setDuration(300L)
            .withEndAction {
                splash.visibility = View.GONE
                (splash.parent as? ViewGroup)?.removeView(splash)
                splashOverlay = null
                maybeRequestNotificationPermission()
            }
            .start()
    }

    private fun maybeRequestNotificationPermission() {
        if (autoRequestedNotif) return
        val granted = WesalNotificationScheduler.hasNotificationPermission(this)
        webView?.evaluateJavascript(
            "if(window.onNativeNotificationStatusChanged){window.onNativeNotificationStatusChanged($granted);}",
            null
        )
        if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            autoRequestedNotif = true
            mainHandler.postDelayed({ triggerNotificationPermissionRequest() }, 450L)
        }
    }

    private fun triggerNotificationPermissionRequest() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (!WesalNotificationScheduler.hasNotificationPermission(this)) {
                requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun handleBackNavigation() {
        val wv = webView
        if (wv == null || !isPageLoaded) {
            showExitConfirmation()
            return
        }
        wv.evaluateJavascript(
            "(function(){ return window.handleAndroidBack ? window.handleAndroidBack() : 'home'; })()"
        ) { raw ->
            val result = runCatching { JSONTokener(raw ?: "\"home\"").nextValue().toString() }
                .getOrDefault("home")
            when (result) {
                "handled" -> Unit
                "exit_camouflage" -> moveTaskToBack(true)
                else -> showExitConfirmation()
            }
        }
    }

    private fun showExitConfirmation() {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.exit_confirm_title)
            .setMessage(R.string.exit_confirm_message)
            .setPositiveButton(R.string.exit_confirm_yes) { _, _ -> finish() }
            .setNegativeButton(R.string.exit_confirm_no, null)
            .show()
    }

    private fun dispatchPendingTargetView() {
        val target = pendingTargetView ?: return
        if (!isPageLoaded) return
        val safeTarget = target.replace(Regex("[^a-z]"), "")
        if (safeTarget.isNotEmpty()) {
            webView?.evaluateJavascript(
                "if(window.onNativeNotificationOpen){window.onNativeNotificationOpen('$safeTarget');}",
                null
            )
        }
        pendingTargetView = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(): WebView {
        return WebView(this).apply {
            setBackgroundColor(Color.parseColor("#0B0711"))
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = WebView.OVER_SCROLL_NEVER

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                cacheMode = WebSettings.LOAD_DEFAULT
                mediaPlaybackRequiresUserGesture = false
                textZoom = 100
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }

            addJavascriptInterface(
                WesalJsBridge(
                    context = this@MainActivity,
                    onRequestNotifPermission = { triggerNotificationPermissionRequest() }
                ),
                "WesalNative"
            )

            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(msg: ConsoleMessage): Boolean {
                    if (msg.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                        Log.e(logTag, "JS ERROR: ${msg.message()} (${msg.sourceId()}:${msg.lineNumber()})")
                    }
                    return true
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val uri = request?.url ?: return null
                    return WesalAssetLoader.intercept(this@MainActivity, uri)
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val uri = request?.url ?: return false
                    if (WesalAssetLoader.HOST.equals(uri.host, ignoreCase = true)) {
                        return false
                    }
                    if (uri.scheme == "https" || uri.scheme == "http" || uri.scheme == "mailto") {
                        runCatching {
                            startActivity(Intent(Intent.ACTION_VIEW, uri))
                        }
                    }
                    return true
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    Log.d(logTag, "Loaded: $url")
                    isPageLoaded = true
                    dispatchPendingTargetView()
                    mainHandler.postDelayed({ dismissSplash() }, 250L)
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame == true) {
                        Log.e(logTag, "Main frame error: ${error?.description}")
                        dismissSplash()
                    }
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?
                ): Boolean {
                    Log.e(logTag, "WebView render process gone, recreating activity")
                    recreate()
                    return true
                }
            }
        }
    }

    private fun createSplashOverlay(): View {
        val density = resources.displayMetrics.density
        val cairoTypeface = runCatching {
            ResourcesCompat.getFont(this, R.font.cairo)
        }.getOrNull() ?: Typeface.DEFAULT_BOLD

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor("#1F0A16"),
                    Color.parseColor("#160F21"),
                    Color.parseColor("#0B0711")
                )
            )

            val logo = ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.wesal_splash_logo)
                contentDescription = getString(R.string.app_name)
                scaleType = ImageView.ScaleType.FIT_CENTER
                val sizePx = (128 * density).toInt()
                layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                    bottomMargin = (18 * density).toInt()
                }
            }

            val title = TextView(this@MainActivity).apply {
                text = getString(R.string.app_name)
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
                typeface = Typeface.create(cairoTypeface, Typeface.BOLD)
                gravity = Gravity.CENTER
            }

            val subtitle = TextView(this@MainActivity).apply {
                text = getString(R.string.splash_subtitle)
                setTextColor(Color.parseColor("#FBBF24"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = cairoTypeface
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = (6 * density).toInt()
                }
            }

            addView(logo)
            addView(title)
            addView(subtitle)
        }
    }
}

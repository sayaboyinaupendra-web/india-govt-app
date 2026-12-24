package `in`.indiagovt.serviceshub

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.Manifest
import android.content.pm.PackageManager
import android.app.Activity
import android.speech.RecognizerIntent
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import androidx.activity.result.contract.ActivityResultContracts
import org.json.JSONObject
import android.webkit.WebChromeClient
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.CookieManager
import android.webkit.WebViewClient
import android.widget.ProgressBar
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar
    private var pendingGeoOrigin: String? = null
    private var pendingGeoCallback: GeolocationPermissions.Callback? = null
    private var pendingAudioPermissionRequest: PermissionRequest? = null

    private val voiceInputLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotEmpty()) {
                val quoted = JSONObject.quote(spoken)
                webView.evaluateJavascript("window.__onNativeVoiceResult && window.__onNativeVoiceResult($quoted)", null)
            } else {
                webView.evaluateJavascript("window.__onNativeVoiceError && window.__onNativeVoiceError('empty')", null)
            }
        } else {
            webView.evaluateJavascript("window.__onNativeVoiceError && window.__onNativeVoiceError('cancelled')", null)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webView)
        progressBar = findViewById(R.id.progressBar)

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.setSupportMultipleWindows(false)
        settings.allowFileAccess = true
        settings.loadsImagesAutomatically = true
        settings.setGeolocationEnabled(true)
        settings.javaScriptCanOpenWindowsAutomatically = true

        // Enable cookies for Indian govt portals, APSRTC, IRCTC & MeeBhoomi
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                val hasLoc = ContextCompat.checkSelfPermission(
                    this@MainActivity, Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                if (!hasLoc) {
                    pendingGeoOrigin = origin
                    pendingGeoCallback = callback
                    ActivityCompat.requestPermissions(
                        this@MainActivity,
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        ),
                        1001
                    )
                } else {
                    callback?.invoke(origin, true, false)
                }
            }
            override fun onPermissionRequest(request: PermissionRequest?) {
                if (request == null) return
                val wantsAudio = request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                if (wantsAudio) {
                    val hasMic = ContextCompat.checkSelfPermission(
                        this@MainActivity, Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasMic) {
                        request.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
                    } else {
                        pendingAudioPermissionRequest = request
                        ActivityCompat.requestPermissions(
                            this@MainActivity,
                            arrayOf(Manifest.permission.RECORD_AUDIO),
                            1002
                        )
                    }
                } else {
                    request.deny()
                }
            }

            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress < 100) {
                    progressBar.visibility = View.VISIBLE
                    progressBar.progress = newProgress
                } else {
                    progressBar.visibility = View.GONE
                }
            }
        }

        val mobileUserAgent = settings.userAgentString
        var preferDesktopView = true
        val desktopUserAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"

        fun applyViewModeForUrl(url: String) {
            if (url.startsWith("file://")) {
                settings.userAgentString = mobileUserAgent
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
            } else {
                // Force Desktop View when enabled (default ON) for all external websites
                settings.userAgentString = if (preferDesktopView) desktopUserAgent else mobileUserAgent
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                if (url != null) applyViewModeForUrl(url)
                super.onPageStarted(view, url, favicon)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return false
                // Open phone calls, emails, and WhatsApp in their native apps
                if (url.startsWith("tel:") || url.startsWith("mailto:") || url.startsWith("https://wa.me/") || url.startsWith("geo:") || url.startsWith("https://www.google.com/maps") || url.startsWith("https://maps.google.com")) {
                    return try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        true
                    } catch (e: Exception) {
                        false
                    }
                }
                // Open all HTTP/HTTPS websites inside the app in Desktop View!
                applyViewModeForUrl(url)
                view?.loadUrl(url)
                return true
            }
        }

        webView.addJavascriptInterface(object {
            @android.webkit.JavascriptInterface
            fun setDesktopMode(enabled: Boolean) {
                preferDesktopView = enabled
                runOnUiThread {
                    val currentUrl = webView.url ?: return@runOnUiThread
                    if (!currentUrl.startsWith("file://")) {
                        settings.userAgentString = if (enabled) desktopUserAgent else mobileUserAgent
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        webView.reload()
                    }
                }
            }

            @android.webkit.JavascriptInterface
            fun openInAppWebView(url: String) {
                runOnUiThread {
                    applyViewModeForUrl(url)
                    webView.loadUrl(url)
                }
            }

            @android.webkit.JavascriptInterface
            fun requestFreshLocation() {
                runOnUiThread {
                    val hasFine = ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    val hasCoarse = ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    if (!hasFine && !hasCoarse) {
                        ActivityCompat.requestPermissions(
                            this@MainActivity,
                            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                            1001
                        )
                        return@runOnUiThread
                    }
                    try {
                        val lm = getSystemService(LOCATION_SERVICE) as android.location.LocationManager
                        val provider = if (lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER))
                            android.location.LocationManager.GPS_PROVIDER
                        else
                            android.location.LocationManager.NETWORK_PROVIDER
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                            lm.getCurrentLocation(provider, null, mainExecutor) { loc ->
                                if (loc != null) {
                                    webView.evaluateJavascript("window.__onNativeGps && window.__onNativeGps(${loc.latitude}, ${loc.longitude}, ${loc.accuracy})", null)
                                }
                            }
                        } else {
                            @Suppress("DEPRECATION")
                            lm.requestSingleUpdate(provider, object : android.location.LocationListener {
                                override fun onLocationChanged(loc: android.location.Location) {
                                    webView.evaluateJavascript("window.__onNativeGps && window.__onNativeGps(${loc.latitude}, ${loc.longitude}, ${loc.accuracy})", null)
                                }
                            }, mainLooper)
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            }

            @android.webkit.JavascriptInterface
            fun getNativeLocation(): String {
                return try {
                    val hasFine = ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    val hasCoarse = ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    if (!hasFine && !hasCoarse) {
                        runOnUiThread {
                            ActivityCompat.requestPermissions(
                                this@MainActivity,
                                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                                1001
                            )
                        }
                        return ""
                    }
                    val lm = getSystemService(LOCATION_SERVICE) as android.location.LocationManager
                    val now = System.currentTimeMillis()
                    val gps = lm.getLastKnownLocation(android.location.LocationManager.GPS_PROVIDER)
                    val net = lm.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER)
                    val loc = listOfNotNull(gps, net)
                        .filter { (now - it.time) < 120_000L }
                        .minByOrNull { it.accuracy }
                    if (loc != null) "${loc.latitude},${loc.longitude}" else ""
                } catch (e: Exception) {
                    ""
                }
            }

            @android.webkit.JavascriptInterface
            fun startVoiceInput(lang: String) {
                runOnUiThread {
                    try {
                        val safeLang = if (lang.isNullOrBlank()) "te-IN" else lang
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, safeLang)
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, safeLang)
                            putExtra(RecognizerIntent.EXTRA_PROMPT, "తెలుగు / English లో మాట్లాడండి...")
                        }
                        voiceInputLauncher.launch(intent)
                    } catch (e: Exception) {
                        val msg = JSONObject.quote(e.message ?: "Voice unavailable")
                        webView.evaluateJavascript("window.__onNativeVoiceError && window.__onNativeVoiceError($msg)", null)
                    }
                }
            }

            @android.webkit.JavascriptInterface
            fun openInExternalBrowser(url: String) {
                runOnUiThread {
                    try {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        startActivity(intent)
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            }
        }, "AndroidBridge")

        // Load our bundled India & AP Govt Services Hub
        webView.loadUrl("file:///android_asset/index.html")

        // Smart Back Button:
        // 1) If viewing an external website, go back in WebView history (or return to hub home).
        // 2) If inside the hub app, let JS close modals/viewer or return to Websites tab before exiting.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val curUrl = webView.url ?: ""
                if (curUrl.isNotEmpty() && !curUrl.startsWith("file://")) {
                    if (webView.canGoBack()) {
                        webView.goBack()
                    } else {
                        applyViewModeForUrl("file:///android_asset/index.html")
                        webView.loadUrl("file:///android_asset/index.html")
                    }
                    return
                }
                webView.evaluateJavascript(
                    "(function(){ return window.handleAppBack ? window.handleAppBack() : false; })()"
                ) { result ->
                    if (result != "true") {
                        if (webView.canGoBack()) {
                            webView.goBack()
                        } else {
                            finish()
                        }
                    }
                }
            }
        })
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1001) {
            val granted = grantResults.any { it == PackageManager.PERMISSION_GRANTED }
            pendingGeoCallback?.invoke(pendingGeoOrigin, granted, false)
            pendingGeoCallback = null
            pendingGeoOrigin = null
        } else if (requestCode == 1002) {
            val granted = grantResults.any { it == PackageManager.PERMISSION_GRANTED }
            if (granted) {
                pendingAudioPermissionRequest?.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
            } else {
                pendingAudioPermissionRequest?.deny()
            }
            pendingAudioPermissionRequest = null
        }
    }
}

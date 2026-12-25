package mg.mivoara.mepassadmin

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

class MainActivity : Activity() {
    private lateinit var webView: WebView
    private lateinit var splash: ImageView

    // Callback en attente du choix de fichier (photo) demandé par la page web
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    // Demande micro / caméra de la page (appels) en attente de la réponse de l'utilisateur
    private var webPermission: PermissionRequest? = null

    @Suppress("SetJavaScriptEnabled", "DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Barre d'état et barre de navigation : couleur du dernier thème utilisé (Féerie par défaut)
        val themeHex = getSharedPreferences("mepass", MODE_PRIVATE).getString("bar", "#06122A") ?: "#06122A"
        applyBarColor(themeHex)
        // Plein écran : barre d'état (heure, batterie) et barre de navigation du bas masquées
        hideSystemBars()

        webView = WebView(this)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.allowFileAccess = true
        // Permet à la page (file:///android_asset/index.html) de lire tononkalo.json placé à côté
        webView.settings.allowFileAccessFromFileURLs = true
        // Nécessaire pour lire la photo choisie dans la galerie (adresse content://)
        webView.settings.allowContentAccess = true
        // La voix de l'ami doit s'entendre dès qu'il répond, sans toucher l'écran
        webView.settings.mediaPlaybackRequiresUserGesture = false
        // Zoom désactivé (pincement, boutons) et taille du texte fixe
        webView.settings.setSupportZoom(false)
        webView.settings.builtInZoomControls = false
        webView.settings.displayZoomControls = false
        webView.settings.textZoom = 100
        // Pas de sélection de texte par appui long
        webView.isLongClickable = false
        webView.setOnLongClickListener { true }
        webView.isHapticFeedbackEnabled = false
        // Les liens externes (https, mailto...) s'ouvrent dans le navigateur du téléphone (Chrome...), pas dans l'application
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase()
                if (scheme == "http" || scheme == "https" || scheme == "mailto" || scheme == "tel") {
                    try { startActivity(Intent(Intent.ACTION_VIEW, uri)) } catch (e: ActivityNotFoundException) {}
                    return true
                }
                return false   // file:///android_asset/... : reste dans l'application
            }
        }
        // Permet à la page (index.html) de changer la couleur des barres selon le thème choisi
        webView.addJavascriptInterface(BarBridge(), "AndroidBar")
        // Empreinte digitale du téléphone (ouvre l'application sans rien afficher à l'écran)
        webView.addJavascriptInterface(BioBridge(this, webView), "AndroidBio")
        // Enregistrement d'une photo reçue : AndroidFile.saveImage("data:image/jpeg;base64,...")
        webView.addJavascriptInterface(FileBridge(), "AndroidFile")
        webView.webChromeClient = object : WebChromeClient() {
            // Appels vocaux et vidéo : la page demande le micro / la caméra
            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread { askMedia(request) }
            }

            override fun onPermissionRequestCanceled(request: PermissionRequest) {
                if (webPermission == request) webPermission = null
            }

            // Sans cette méthode, <input type="file"> ne fait rien dans une WebView
            override fun onShowFileChooser(
                view: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                params: FileChooserParams?
            ): Boolean {
                filePathCallback?.onReceiveValue(null)
                filePathCallback = callback
                return try {
                    val intent = params?.createIntent()
                        ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "image/*"
                        }
                    startActivityForResult(intent, REQ_FILE)
                    true
                } catch (e: ActivityNotFoundException) {
                    filePathCallback?.onReceiveValue(null)
                    filePathCallback = null
                    false
                }
            }
        }

        // Image de démarrage affichée par-dessus la page, puis retirée en fondu
        // Fond = couleur du thème actif ; le logo ADMIN est affiché au centre
        val themeColor = try { Color.parseColor(themeHex) } catch (e: IllegalArgumentException) { Color.parseColor("#06122A") }
        val padPx = (56 * resources.displayMetrics.density).toInt()
        splash = ImageView(this)
        splash.setImageResource(R.drawable.splash_logo)
        splash.scaleType = ImageView.ScaleType.CENTER_INSIDE
        splash.setPadding(padPx, padPx, padPx, padPx)
        splash.setBackgroundColor(themeColor)
        // Thème clair (Océan) : le logo, clair à l'origine, passe en bleu foncé pour rester visible
        if (isLight(themeColor)) splash.setColorFilter(Color.parseColor("#1F4A6E"), PorterDuff.Mode.SRC_IN)

        val root = FrameLayout(this)
        root.addView(
            webView,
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
        setContentView(root)
        // Plein écran : Android ne réduit pas la page quand le clavier s'affiche, on le fait nous-mêmes
        // (la barre de message reste ainsi juste au-dessus du clavier, et l'en-tête ne bouge pas)
        root.viewTreeObserver.addOnGlobalLayoutListener {
            val visible = Rect()
            root.getWindowVisibleDisplayFrame(visible)
            val pos = IntArray(2)
            root.getLocationOnScreen(pos)
            val hidden = pos[1] + root.height - visible.bottom
            val margin = if (hidden > root.height * 0.15) hidden else 0
            val lp = webView.layoutParams as FrameLayout.LayoutParams
            if (lp.bottomMargin != margin) {
                lp.bottomMargin = margin
                webView.layoutParams = lp
            }
        }

        // Rappel horaire du check-in (notification hors de l'application) + widget de l'écran d'accueil
        Reminder.ensureChannel(this)
        Reminder.schedule(this)
        CheckinWidget.updateAll(this)
        if (Build.VERSION.SDK_INT >= 33 && savedInstanceState == null &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
        }

        if (savedInstanceState == null) {
            webView.loadUrl("file:///android_asset/index.html")
            Handler(Looper.getMainLooper()).postDelayed({ hideSplash() }, SPLASH_MS)
        } else {
            webView.restoreState(savedInstanceState)
            splash.visibility = View.GONE
        }
    }

    // Photo en attente du choix de l'emplacement (Android 9 et plus ancien)
    private var pendingImage: ByteArray? = null

    inner class FileBridge {
        // Lit le texte d'un QR code dans une photo ; "" si aucun QR code n'est reconnu
        @JavascriptInterface
        fun readQr(dataUrl: String): String = try {
            val bytes = Base64.decode(dataUrl.substringAfter("base64,"), Base64.DEFAULT)
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)!!
            val px = IntArray(bmp.width * bmp.height)
            bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            val image = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(bmp.width, bmp.height, px)))
            val hints = mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.CHARACTER_SET to "UTF-8")
            QRCodeReader().decode(image, hints).text
        } catch (e: Exception) { "" }

        @JavascriptInterface
        fun saveImage(dataUrl: String) {
            val bytes = try {
                Base64.decode(dataUrl.substringAfter("base64,"), Base64.DEFAULT)
            } catch (e: IllegalArgumentException) { showSaved(false); return }
            val name = "discussion_" + System.currentTimeMillis() + ".jpg"
            if (Build.VERSION.SDK_INT >= 29) {
                // Galerie, dossier Pictures/ME Pass : aucune autorisation nécessaire
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ME Pass")
                }
                val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                val ok = uri != null && writeImage(uri, bytes)
                if (!ok && uri != null) contentResolver.delete(uri, null, null)
                showSaved(ok)
            } else runOnUiThread {
                pendingImage = bytes
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/jpeg"
                    putExtra(Intent.EXTRA_TITLE, name)
                }
                try { startActivityForResult(intent, REQ_SAVE) } catch (e: ActivityNotFoundException) { showSaved(false) }
            }
        }
    }

    private fun writeImage(uri: Uri, bytes: ByteArray): Boolean = try {
        contentResolver.openOutputStream(uri)?.use { it.write(bytes); true } ?: false
    } catch (e: Exception) { false }

    private fun showSaved(ok: Boolean) {
        runOnUiThread {
            Toast.makeText(this, if (ok) "Photo enregistrée" else "Enregistrement impossible", Toast.LENGTH_SHORT).show()
        }
    }

    private fun androidPermissions(request: PermissionRequest): List<String> {
        val list = mutableListOf<String>()
        if (PermissionRequest.RESOURCE_AUDIO_CAPTURE in request.resources) list.add(Manifest.permission.RECORD_AUDIO)
        if (PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources) list.add(Manifest.permission.CAMERA)
        return list
    }

    private fun askMedia(request: PermissionRequest) {
        val needed = androidPermissions(request)
        // Seule la page de l'application (file://) peut utiliser le micro et la caméra
        if (needed.isEmpty() || request.origin.scheme != "file") { request.deny(); return }
        val missing = if (Build.VERSION.SDK_INT >= 23)
            needed.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        else emptyList()
        if (missing.isEmpty()) { request.grant(request.resources); return }
        webPermission?.deny()
        webPermission = request
        requestPermissions(missing.toTypedArray(), REQ_MEDIA)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_MEDIA || Build.VERSION.SDK_INT < 23) return
        val request = webPermission ?: return
        webPermission = null
        if (androidPermissions(request).all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED })
            request.grant(request.resources)
        else request.deny()
    }

    // Appelé depuis la page : AndroidBar.setBarColor("#06122a")
    inner class BarBridge {
        @JavascriptInterface
        fun setBarColor(hex: String) {
            // Mémorise la couleur du thème pour l'écran de démarrage suivant
            try { Color.parseColor(hex); getSharedPreferences("mepass", MODE_PRIVATE).edit().putString("bar", hex).apply() } catch (e: IllegalArgumentException) {}
            runOnUiThread { applyBarColor(hex) }
        }
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
    }

    // Les barres reviennent après un geste ou le clavier : on les recache
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun isLight(c: Int) = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) > 160

    @Suppress("DEPRECATION")
    private fun applyBarColor(hex: String) {
        val c = try { Color.parseColor(hex) } catch (e: IllegalArgumentException) { return }
        window.statusBarColor = c
        window.navigationBarColor = c
        window.decorView.setBackgroundColor(c)
        // Icônes sombres si la couleur est claire (thème Océan), blanches sinon
        val light = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) > 160
        if (Build.VERSION.SDK_INT >= 23) {
            var f = window.decorView.systemUiVisibility
            f = if (light) f or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                else f and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            if (Build.VERSION.SDK_INT >= 26) {
                f = if (light) f or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                    else f and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
            }
            window.decorView.systemUiVisibility = f or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    private fun hideSplash() {
        if (isFinishing || splash.visibility == View.GONE) return
        splash.animate().alpha(0f).setDuration(400).withEndAction {
            splash.visibility = View.GONE
        }.start()
    }

    @Deprecated("Deprecated in Android")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQ_FILE) {
            val result = if (resultCode == RESULT_OK)
                WebChromeClient.FileChooserParams.parseResult(resultCode, data)
            else null
            filePathCallback?.onReceiveValue(result)
            filePathCallback = null
            return
        }
        if (requestCode == REQ_SAVE) {
            val bytes = pendingImage
            val uri = data?.data
            pendingImage = null
            if (resultCode == RESULT_OK && bytes != null && uri != null) showSaved(writeImage(uri, bytes))
            return
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        webView.saveState(outState)
        super.onSaveInstanceState(outState)
    }

    @Deprecated("Deprecated in Android")
    override fun onBackPressed() {
        // La page gère d'abord le retour (fermer une fenêtre, revenir à l'accueil...).
        // Si elle ne peut plus reculer, on quitte l'application.
        webView.evaluateJavascript(
            "(function(){return !!(window.__androidBack && window.__androidBack());})()"
        ) { handled ->
            if (handled != "true") finish()
        }
    }

    companion object {
        private const val REQ_FILE = 1001
        private const val REQ_NOTIF = 1002
        private const val REQ_MEDIA = 1003
        private const val REQ_SAVE = 1004
        private const val SPLASH_MS = 2200L   // durée d'affichage de l'image de démarrage
    }
}

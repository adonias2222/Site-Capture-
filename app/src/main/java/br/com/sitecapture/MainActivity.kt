package br.com.sitecapture

import android.app.Activity
import android.os.Bundle
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.webkit.*
import android.view.inputmethod.EditorInfo
import android.widget.*
import android.content.Intent
import android.graphics.Color
import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var address: EditText
    private lateinit var status: TextView
    private lateinit var captureButton: Button
    private lateinit var sessionDir: File
    private var capturing = false
    private var pageCount = 0
    private var resourceCount = 0
    private val visited = linkedSetOf<String>()
    private val resources = JSONArray()
    private val io = Executors.newSingleThreadExecutor()
    private val createZipCode = 41

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sessionDir = newSession()
        buildUi()
        configureWebView()
        web.loadUrl("https://example.com")
    }

    private fun newSession(): File {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        return File(getExternalFilesDir(null), "SiteCapture/$stamp").apply { mkdirs() }
    }

    private fun buildUi() {
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12, 12, 12, 8)
            setBackgroundColor(Color.rgb(248, 249, 252))
        }
        val heading = TextView(this).apply {
            text = "SITE CAPTURE"
            textSize = 20f
            setTextColor(Color.rgb(25, 40, 65))
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        outer.addView(heading)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        address = EditText(this).apply {
            hint = "https://site.com"
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_GO
            textSize = 14f
        }
        row.addView(address, LinearLayout.LayoutParams(0, dp(48), 1f))
        val go = Button(this).apply {
            text = "IR"
            setOnClickListener { navigate() }
        }
        row.addView(go)
        outer.addView(row)
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        captureButton = Button(this).apply {
            text = "Iniciar captura"
            setOnClickListener { toggleCapture() }
        }
        actions.addView(captureButton, LinearLayout.LayoutParams(0, dp(48), 1f))
        val export = Button(this).apply {
            text = "Exportar ZIP"
            setOnClickListener { exportZip() }
        }
        actions.addView(export, LinearLayout.LayoutParams(0, dp(48), 1f))
        outer.addView(actions)
        status = TextView(this).apply {
            text = "Pronto • abra um site e inicie a captura"
            textSize = 12f
            setTextColor(Color.DKGRAY)
            setPadding(2, 4, 2, 8)
        }
        outer.addView(status)
        web = WebView(this)
        outer.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(outer)
    }

    private fun configureWebView() {
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadsImagesAutomatically = true
            useWideViewPort = true
            loadWithOverviewMode = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            allowFileAccess = false
            allowContentAccess = false
        }
        CookieManager.getInstance().setAcceptCookie(true)
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val u = request?.url ?: return false
                return u.scheme !in listOf("http", "https")
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                address.setText(url ?: "")
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                address.setText(url ?: "")
                if (capturing && url != null && url.startsWith("https://")) captureCurrentPage(url)
                updateStatus()
            }

            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val req = request ?: return null
                val u = req.url.toString()
                if (!capturing || req.method != "GET" || !u.startsWith("https://")) return null
                return try {
                    val conn = URL(u).openConnection() as HttpURLConnection
                    conn.connectTimeout = 7000
                    conn.readTimeout = 10000
                    conn.instanceFollowRedirects = true
                    conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
                    val code = conn.responseCode
                    if (code !in 200..299) { conn.disconnect(); null }
                    else {
                        val type = conn.contentType ?: "application/octet-stream"
                        val bytes = conn.inputStream.use { it.readBytes() }
                        saveResource(u, type, bytes)
                        val mime = type.substringBefore(";").ifBlank { "application/octet-stream" }
                        val charset = Regex("charset=([^;]+)", RegexOption.IGNORE_CASE).find(type)?.groupValues?.get(1) ?: "UTF-8"
                        val headers = mapOf("Access-Control-Allow-Origin" to "*")
                        conn.disconnect()
                        WebResourceResponse(mime, charset, code, "OK", headers, ByteArrayInputStream(bytes))
                    }
                } catch (_: Exception) { null }
            }
        }
    }

    private fun navigate() {
        var target = address.text.toString().trim()
        if (target.isBlank()) return
        if (!target.matches(Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*"))) target = "https://$target"
        val uri = Uri.parse(target)
        if (uri.scheme != "https" && uri.scheme != "http") {
            Toast.makeText(this, "Use um endereço HTTP ou HTTPS", Toast.LENGTH_SHORT).show()
            return
        }
        web.loadUrl(target)
    }

    private fun toggleCapture() {
        capturing = !capturing
        captureButton.text = if (capturing) "Parar captura" else "Continuar captura"
        if (capturing) web.url?.let { if (it.startsWith("https://")) captureCurrentPage(it) }
        updateStatus()
    }

    private fun captureCurrentPage(url: String) {
        if (!visited.add(url)) return
        runOnUiThread { status.text = "Capturando página ${visited.size}…" }
        val js = """
            (function(){
              const styles = [...document.querySelectorAll('style')].map(x=>x.outerHTML).join('\\n');
              const links = [...document.querySelectorAll('link[rel=stylesheet]')].map(x=>x.href);
              const imgs = [...document.images].map(x=>x.currentSrc || x.src);
              const data = {url: location.href, title: document.title, html: '<!doctype html>\\n'+document.documentElement.outerHTML,
                styles: styles, stylesheets: links, images: imgs, viewport:{width:innerWidth,height:innerHeight},
                capturedAt:new Date().toISOString()};
              return JSON.stringify(data);
            })();
        """.trimIndent()
        web.evaluateJavascript(js) { encoded ->
            try {
                val raw = decodeJsString(encoded) ?: return@evaluateJavascript
                val obj = JSONObject(raw)
                val pages = File(sessionDir, "pages").apply { mkdirs() }
                val slug = "page-${visited.size.toString().padStart(3, '0')}"
                File(pages, "$slug.html").writeText(obj.optString("html"), Charsets.UTF_8)
                val metaDir = File(sessionDir, "metadata").apply { mkdirs() }
                File(metaDir, "$slug.json").writeText(obj.toString(2), Charsets.UTF_8)
                saveScreenshot(slug)
                pageCount++
                updateStatus()
            } catch (_: Exception) { }
        }
    }

    private fun decodeJsString(value: String): String? {
        return try {
            if (value == "null") null else JSONArray("[$value]").getString(0)
        } catch (_: Exception) { null }
    }

    private fun saveScreenshot(slug: String) {
        try {
            val w = web.width.coerceAtLeast(1)
            val h = web.height.coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            web.draw(Canvas(bmp))
            val dir = File(sessionDir, "screenshots").apply { mkdirs() }
            File(dir, "$slug.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
            bmp.recycle()
        } catch (_: Exception) { }
    }

    private fun saveResource(url: String, contentType: String, bytes: ByteArray): File? {
        return try {
            val ext = when {
                contentType.contains("css") -> "css"
                contentType.contains("javascript") -> "js"
                contentType.contains("image/png") -> "png"
                contentType.contains("image/jpeg") -> "jpg"
                contentType.contains("image/svg") -> "svg"
                contentType.contains("font") || contentType.contains("woff") -> "font"
                contentType.contains("html") -> "html"
                else -> "bin"
            }
            val name = "res-${url.hashCode().toUInt().toString(16)}.$ext"
            val dir = File(sessionDir, "assets").apply { mkdirs() }
            val file = File(dir, name)
            if (!file.exists()) file.writeBytes(bytes)
            synchronized(resources) {
                resources.put(JSONObject().put("url", url).put("contentType", contentType).put("file", "assets/$name").put("bytes", bytes.size))
            }
            resourceCount++
            file
        } catch (_: Exception) { null }
    }

    private fun updateStatus() {
        runOnUiThread {
            status.text = "Captura: ${if (capturing) "ATIVA" else "pausada"} • Páginas: $pageCount • Recursos: $resourceCount"
        }
    }

    private fun exportZip() {
        if (pageCount == 0 && resourceCount == 0) {
            Toast.makeText(this, "Ainda não há conteúdo capturado.", Toast.LENGTH_SHORT).show()
            return
        }
        val meta = File(sessionDir, "metadata").apply { mkdirs() }
        File(meta, "resources.json").writeText(resources.toString(2))
        File(meta, "visited-urls.json").writeText(JSONArray(visited.toList()).toString(2))
        File(sessionDir, "README.txt").writeText(
            "Site Capture\\nCaptura manual de páginas visitadas e recursos públicos GET.\\n" +
            "Alguns recursos podem não ser salvos por CORS, autenticação, streaming ou limitações do WebView.\\n"
        )
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
            putExtra(Intent.EXTRA_TITLE, "site-capture.zip")
        }
        startActivityForResult(intent, createZipCode)
    }

    @Deprecated("Deprecated in Android API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == createZipCode && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            io.execute {
                try {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        ZipOutputStream(BufferedOutputStream(out)).use { zip ->
                            sessionDir.walkTopDown().filter { it.isFile }.forEach { file ->
                                val rel = file.relativeTo(sessionDir).invariantSeparatorsPath
                                zip.putNextEntry(ZipEntry(rel))
                                file.inputStream().use { it.copyTo(zip) }
                                zip.closeEntry()
                            }
                        }
                    }
                    runOnUiThread { Toast.makeText(this, "ZIP exportado.", Toast.LENGTH_LONG).show() }
                } catch (e: Exception) {
                    runOnUiThread { Toast.makeText(this, "Falha ao exportar: ${e.message}", Toast.LENGTH_LONG).show() }
                }
            }
        }
    }

    private fun dp(v: Int) = (v * getResources().displayMetrics.density).toInt()

    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        web.destroy()
        io.shutdown()
        super.onDestroy()
    }
}

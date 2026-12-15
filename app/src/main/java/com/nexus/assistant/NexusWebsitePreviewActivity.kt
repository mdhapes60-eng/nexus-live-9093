package com.nexus.assistant

import android.app.Activity
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.File

class NexusWebsitePreviewActivity : Activity() {
    private var preview: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val path = intent.getStringExtra("index_path").orEmpty()
        val root = File(filesDir, "nexus-previews").canonicalFile
        val index = File(path).canonicalFile
        if (!index.path.startsWith(root.path + File.separator) || !index.isFile || index.name != "index.html") {
            finish()
            return
        }
        val web = WebView(this)
        preview = web
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = true
        web.settings.allowContentAccess = false
        web.settings.allowFileAccessFromFileURLs = false
        web.settings.allowUniversalAccessFromFileURLs = false
        web.webChromeClient = WebChromeClient()
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val target = request?.url ?: return true
                return target.scheme != "file" || !target.path.orEmpty().startsWith(root.path)
            }
        }
        setContentView(web)
        web.loadUrl("file://" + index.absolutePath)
    }

    override fun onDestroy() {
        preview?.apply { stopLoading(); loadUrl("about:blank"); destroy() }
        preview = null
        super.onDestroy()
    }
}

package com.livemusicmoment.app

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Message
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.*
import android.window.OnBackInvokedDispatcher
import androidx.credentials.*
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.*
import org.json.JSONObject

class MainActivity : Activity() {
  private lateinit var web: WebView
  private var picker: ValueCallback<Array<Uri>>? = null
  private var authCancel: CancellationSignal? = null

  companion object {
    private const val FILE_PICKER_REQ = 1
    private const val APP_HOST = "com.livemusicmoment.app"
  }

  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    web = WebView(this)
    web.setBackgroundColor(Color.parseColor("#0A0809"))

    if (Build.VERSION.SDK_INT >= 30) {
      window.setDecorFitsSystemWindows(false)
      window.insetsController?.setSystemBarsAppearance(
        0,
        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
          WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
      )
    }
    web.setOnApplyWindowInsetsListener { v, insets ->
      if (Build.VERSION.SDK_INT >= 30) {
        val bars = insets.getInsets(
          WindowInsets.Type.systemBars() or
            WindowInsets.Type.displayCutout() or
            WindowInsets.Type.ime()
        )
        v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
        WindowInsets.CONSUMED
      } else {
        @Suppress("DEPRECATION")
        v.setPadding(
          insets.systemWindowInsetLeft,
          insets.systemWindowInsetTop,
          insets.systemWindowInsetRight,
          insets.systemWindowInsetBottom
        )
        @Suppress("DEPRECATION")
        insets.consumeSystemWindowInsets()
      }
    }

    web.settings.apply {
      javaScriptEnabled = true
      domStorageEnabled = true
      mediaPlaybackRequiresUserGesture = false
      mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOWED
      allowFileAccess = false
      allowContentAccess = true
      setSupportMultipleWindows(true)
    }

    web.webViewClient = object : WebViewClient() {
      override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
        val url = req.url ?: return false
        if (url.host == APP_HOST) return false
        return openExternal(url)
      }

      override fun onReceivedError(view: WebView, req: WebResourceRequest, err: WebResourceError) {
        if (req.isForMainFrame) {
          js("window.onNetError&&onNetError(${JSONObject.quote(err.description?.toString() ?: "Network error")})")
        }
      }

      override fun onReceivedHttpError(view: WebView, req: WebResourceRequest, resp: WebResourceResponse) {
        if (req.isForMainFrame && resp.statusCode >= 400) {
          js("window.onNetError&&onNetError('HTTP ${resp.statusCode}')")
        }
      }

      override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, err: SslError) {
        handler.cancel()
      }
    }

    web.webChromeClient = object : WebChromeClient() {
      override fun onShowFileChooser(
        v: WebView,
        cb: ValueCallback<Array<Uri>>,
        p: FileChooserParams
      ): Boolean {
        picker?.onReceiveValue(null)
        picker = cb
        val accept = p.acceptTypes.firstOrNull { it.isNotBlank() } ?: "audio/*"
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
          type = accept
          addCategory(Intent.CATEGORY_OPENABLE)
          putExtra(Intent.EXTRA_ALLOW_MULTIPLE, p.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return try {
          startActivityForResult(intent, FILE_PICKER_REQ)
          true
        } catch (_: ActivityNotFoundException) {
          picker?.onReceiveValue(null)
          picker = null
          false
        }
      }

      override fun onCreateWindow(
        view: WebView,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: Message?
      ): Boolean {
        val href = view.hitTestResult.extra ?: return false
        return try {
          openExternal(Uri.parse(href))
        } catch (_: Exception) {
          false
        }
      }
    }

    web.addJavascriptInterface(object {
      @JavascriptInterface
      fun signIn(id: String) = runOnUiThread { google(id) }
    }, "Android")

    if (Build.VERSION.SDK_INT >= 33) {
      onBackInvokedDispatcher.registerOnBackInvokedCallback(
        OnBackInvokedDispatcher.PRIORITY_DEFAULT
      ) { handleBack() }
    }

    setContentView(web)
    val configJs = try {
      assets.open("config.js").bufferedReader().use { it.readText() }
    } catch (_: Exception) {
      ""
    }
    val html = assets.open("index.html").bufferedReader().use { it.readText() }
      .replace("/*CONFIG*/", configJs)
    web.loadDataWithBaseURL("https://$APP_HOST/", html, "text/html", "utf-8", null)
  }

  private fun openExternal(url: Uri): Boolean {
    val scheme = url.scheme?.lowercase() ?: return true
    if (scheme != "https" && scheme != "http") return true
    return try {
      startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
      true
    } catch (_: ActivityNotFoundException) {
      true
    }
  }

  private fun handleBack() {
    if (!::web.isInitialized || isFinishing || isDestroyed) {
      finish()
      return
    }
    web.evaluateJavascript("(window.closeSheet&&closeSheet())?'1':'0'") { res ->
      if (res == "\"1\"") return@evaluateJavascript
      if (web.canGoBack()) web.goBack() else finish()
    }
  }

  @Deprecated("Deprecated in Java")
  override fun onBackPressed() {
    handleBack()
  }

  override fun onActivityResult(req: Int, res: Int, d: Intent?) {
    super.onActivityResult(req, res, d)
    if (req != FILE_PICKER_REQ) return
    val c = d?.clipData
    val uris = if (res != RESULT_OK) null
      else if (c != null) Array(c.itemCount) { c.getItemAt(it).uri }
      else d?.data?.let { arrayOf(it) }
    picker?.onReceiveValue(uris)
    picker = null
  }

  private fun js(s: String) {
    if (::web.isInitialized && !isFinishing && !isDestroyed) {
      web.evaluateJavascript(s, null)
    }
  }

  private fun google(id: String) {
    authCancel?.cancel()
    val cancel = CancellationSignal()
    authCancel = cancel
    val req = GetCredentialRequest.Builder()
      .addCredentialOption(GetSignInWithGoogleOption.Builder(id).build())
      .build()
    CredentialManager.create(this).getCredentialAsync(
      this, req, cancel, { runOnUiThread(it) },
      object : CredentialManagerCallback<GetCredentialResponse, GetCredentialException> {
        override fun onResult(result: GetCredentialResponse) {
          try {
            val g = GoogleIdTokenCredential.createFrom(result.credential.data)
            js("onLogin(${JSONObject.quote(g.displayName ?: g.id)},${JSONObject.quote(g.id)})")
          } catch (_: Exception) {
            js("onLoginError('Sign-in failed')")
          }
        }
        override fun onError(e: GetCredentialException) {
          js("onLoginError(${JSONObject.quote(e.message ?: "Sign-in failed")})")
        }
      }
    )
  }

  override fun onPause() {
    if (::web.isInitialized) {
      js("window.bg&&bg()")
      web.onPause()
    }
    super.onPause()
  }

  override fun onResume() {
    super.onResume()
    if (::web.isInitialized) web.onResume()
  }

  override fun onStop() {
    if (::web.isInitialized) js("window.bg&&bg()")
    super.onStop()
  }

  override fun onDestroy() {
    authCancel?.cancel()
    picker?.onReceiveValue(null)
    picker = null
    if (::web.isInitialized) {
      web.stopLoading()
      web.removeJavascriptInterface("Android")
      web.destroy()
    }
    super.onDestroy()
  }
}

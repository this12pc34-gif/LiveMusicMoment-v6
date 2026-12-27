package com.livemusicmoment.app
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.*
import android.os.CancellationSignal
import androidx.credentials.*
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.*
import org.json.JSONObject

class MainActivity : Activity() {
  private lateinit var web: WebView
  private var picker: ValueCallback<Array<Uri>>? = null
  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    web = WebView(this)
    web.fitsSystemWindows = true
    web.settings.javaScriptEnabled = true
    web.settings.domStorageEnabled = true
    web.settings.mediaPlaybackRequiresUserGesture = false
    web.webChromeClient = object : WebChromeClient() {
      override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
        picker?.onReceiveValue(null); picker = cb
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("audio/*")
          .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 1)
        return true
      }
    }
    web.addJavascriptInterface(object {
      @JavascriptInterface fun signIn(id: String) = runOnUiThread { google(id) }
    }, "Android")
    setContentView(web)
    val html = assets.open("index.html").bufferedReader().readText()
      .replace("/*CONFIG*/", assets.open("config.js").bufferedReader().readText())
    web.loadDataWithBaseURL("https://com.livemusicmoment.app/", html, "text/html", "utf-8", null)
  }
  override fun onActivityResult(req: Int, res: Int, d: Intent?) {
    super.onActivityResult(req, res, d)
    val c = d?.clipData
    val uris = if (res != RESULT_OK) null else if (c != null) Array(c.itemCount) { c.getItemAt(it).uri } else d?.data?.let { arrayOf(it) }
    picker?.onReceiveValue(uris); picker = null
  }
  private fun js(s: String) = web.evaluateJavascript(s, null)
  private fun google(id: String) {
    val req = GetCredentialRequest.Builder().addCredentialOption(GetSignInWithGoogleOption.Builder(id).build()).build()
    CredentialManager.create(this).getCredentialAsync(this, req, CancellationSignal(), { runOnUiThread(it) },
      object : CredentialManagerCallback<GetCredentialResponse, GetCredentialException> {
        override fun onResult(result: GetCredentialResponse) {
          try {
            val g = GoogleIdTokenCredential.createFrom(result.credential.data)
            js("onLogin(${JSONObject.quote(g.displayName ?: g.id)},${JSONObject.quote(g.id)})")
          } catch (e: Exception) { js("onLoginError('Sign-in failed')") }
        }
        override fun onError(e: GetCredentialException) { js("onLoginError(${JSONObject.quote(e.message ?: "Sign-in failed")})") }
      })
  }
  override fun onStop() { js("window.bg&&bg()"); super.onStop() }
  override fun onDestroy() { web.destroy(); super.onDestroy() }
}

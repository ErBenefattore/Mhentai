package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.model.Gallery
import com.example.model.WebViewAuthMode
import com.example.model.WebViewAuthRequest
import com.example.ui.haptics.LocalAppHaptics
import com.example.ui.theme.AccentMint
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.delay

/**
 * Full-screen Material 3 Expressive in-window WebView session solver.
 * - Strips the Android WebView "; wv" & "Version/x.x" markers from the User-Agent and omits
 *   X-Requested-With so Cloudflare Turnstile treats the session as standard Chrome Mobile.
 * - Allows all Cloudflare / Turnstile / CAPTCHA subresources to load natively without blocking.
 * - Handles onRenderProcessGone cleanly with instant browser + inline cookie fallback.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebViewSessionDialog(
  request: WebViewAuthRequest,
  onCloudflareSolved: (cookie: String, userAgent: String) -> Unit,
  onEHentaiSessionVerified: (cookie: String, userAgent: String, exHentaiEligible: Boolean) -> Unit,
  onDismiss: () -> Unit,
) {
  BackHandler(onBack = onDismiss)

  val context = LocalContext.current
  val haptics = LocalAppHaptics.current
  var cleanedBrowserUa by remember { mutableStateOf(Gallery.DEFAULT_USER_AGENT) }

  var webViewRef by remember { mutableStateOf<WebView?>(null) }
  var currentUrl by remember(request.targetUrl) { mutableStateOf(request.targetUrl) }
  var pageTitle by remember(request.targetUrl) { mutableStateOf("") }
  var loadProgress by remember(request.targetUrl) { mutableIntStateOf(0) }
  var statusText by remember(request) {
    mutableStateOf(
      if (request.mode == WebViewAuthMode.EXHENTAI_LOGIN) {
        "Sign in to your E-Hentai account to check ExHentai eligibility"
      } else {
        "Complete the Cloudflare check below — Mhentai will auto-capture cf_clearance"
      }
    )
  }
  var verified by remember(request) { mutableStateOf(false) }
  var transitionedToExHentai by remember(request) { mutableStateOf(false) }
  var notEligibleNotice by remember(request) { mutableStateOf(false) }

  // Renderer crash recovery state (never loops crashes)
  var webViewGeneration by remember(request) { mutableIntStateOf(0) }
  var rendererUnavailable by remember(request) { mutableStateOf(false) }
  var manualCookieInput by remember(request) { mutableStateOf("") }

  fun safeGetCookie(url: String): String =
    runCatching { CookieManager.getInstance().getCookie(url).orEmpty() }.getOrDefault("")

  fun safeFlushCookies() {
    runCatching { CookieManager.getInstance().flush() }
  }

  fun collectMergedTargetCookies(): String {
    val baseNoSlash = request.targetUrl.trimEnd('/')
    val baseWithSlash = "$baseNoSlash/"
    return mergeCookies(
      safeGetCookie(baseNoSlash),
      safeGetCookie(baseWithSlash),
      safeGetCookie(currentUrl),
    )
  }

  fun captureAndFinishManual() {
    safeFlushCookies()
    if (request.mode == WebViewAuthMode.EXHENTAI_LOGIN) {
      val ehCookie = safeGetCookie("https://e-hentai.org")
      val exCookie = safeGetCookie("https://exhentai.org")
      val merged = mergeCookies(ehCookie, exCookie, manualCookieInput)
      val igneous = extractCookieValue(merged, "igneous")
      val hasMember = extractCookieValue(merged, "ipb_member_id").isNotBlank() &&
        extractCookieValue(merged, "ipb_pass_hash").isNotBlank()
      val eligible = hasMember && isValidIgneous(igneous)
      onEHentaiSessionVerified(merged, cleanedBrowserUa, eligible)
    } else {
      val cookie = mergeCookies(collectMergedTargetCookies(), manualCookieInput)
      onCloudflareSolved(cookie, cleanedBrowserUa)
    }
  }

  // Background cookie watcher for automatic zero-tap dismissal once solved
  LaunchedEffect(request, verified, transitionedToExHentai, rendererUnavailable) {
    while (!verified && !rendererUnavailable) {
      delay(700L)

      if (request.mode == WebViewAuthMode.CLOUDFLARE_CHALLENGE) {
        val cookie = collectMergedTargetCookies()
        val clearance = extractCookieValue(cookie, "cf_clearance")
        val hasCsrf = extractCookieValue(cookie, "csrftoken").isNotBlank()
        val titleClean = pageTitle.trim()
        val isChallengePage = titleClean.isBlank() ||
          titleClean.contains("Just a moment", ignoreCase = true) ||
          titleClean.contains("Attention Required", ignoreCase = true) ||
          titleClean.contains("Checking your browser", ignoreCase = true) ||
          titleClean.contains("Cloudflare", ignoreCase = true) ||
          titleClean.contains("Verify you are human", ignoreCase = true)

        val looksLoaded = loadProgress >= 90 && !isChallengePage
        val ready = looksLoaded && (
          clearance.isNotBlank() ||
            hasCsrf ||
            titleClean.contains("nhentai", ignoreCase = true)
          )

        if (ready) {
          safeFlushCookies()
          val finalCookie = collectMergedTargetCookies()
          verified = true
          statusText = if (extractCookieValue(finalCookie, "cf_clearance").isNotBlank()) {
            "Cloudflare cf_clearance captured! Syncing session…"
          } else {
            "Session verified! Refreshing feed…"
          }
          delay(250L)
          onCloudflareSolved(finalCookie, cleanedBrowserUa)
          break
        }
      } else {
        // EXHENTAI_LOGIN flow
        val forumCookies = safeGetCookie("https://forums.e-hentai.org")
        val ehCookies = safeGetCookie("https://e-hentai.org")
        val exCookies = safeGetCookie("https://exhentai.org")
        val combined = mergeCookies(forumCookies, ehCookies, exCookies)

        val memberId = extractCookieValue(combined, "ipb_member_id")
        val passHash = extractCookieValue(combined, "ipb_pass_hash")

        if (memberId.isNotBlank() && passHash.isNotBlank()) {
          if (!transitionedToExHentai) {
            transitionedToExHentai = true
            statusText = "Account signed in! Checking ExHentai eligibility…"
            runCatching {
              webViewRef?.loadUrl("https://exhentai.org/", mapOf("X-Requested-With" to ""))
            }
          } else if (currentUrl.contains("exhentai.org", ignoreCase = true) && loadProgress >= 90) {
            val igneous = extractCookieValue(exCookies, "igneous")
              .ifBlank { extractCookieValue(combined, "igneous") }
            if (isValidIgneous(igneous)) {
              safeFlushCookies()
              verified = true
              statusText = "ExHentai eligible! Unlocking ExHentai…"
              delay(300L)
              onEHentaiSessionVerified(combined, cleanedBrowserUa, true)
              break
            } else if (igneous.equals("mystery", ignoreCase = true) || pageTitle.isBlank()) {
              safeFlushCookies()
              notEligibleNotice = true
              statusText = "Signed in to E-Hentai — this account is not eligible for ExHentai."
            }
          }
        }
      }
    }
  }

  val touchBlockerInteraction = remember { MutableInteractionSource() }
  Surface(
    modifier = Modifier
      .fillMaxSize()
      .clickable(
        interactionSource = touchBlockerInteraction,
        indication = null,
        onClick = {},
      )
      .testTag("webview_session_dialog"),
    color = MaterialTheme.colorScheme.surface,
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .navigationBarsPadding()
        .imePadding(),
    ) {
      // Top M3E Session Header
      Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 4.dp,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding(),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            IconButton(
              onClick = onDismiss,
              modifier = Modifier.testTag("webview_close_button"),
            ) {
              Icon(Icons.Filled.Close, contentDescription = "Close verification")
            }

            Column(modifier = Modifier.weight(1f)) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Icon(
                  imageVector = if (verified) Icons.Filled.VerifiedUser else Icons.Filled.Lock,
                  contentDescription = null,
                  tint = if (verified) AccentMint else MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(16.dp),
                )
                Text(
                  text = if (request.mode == WebViewAuthMode.EXHENTAI_LOGIN) {
                    "E-Hentai / ExHentai Sign-In"
                  } else {
                    "${request.source.displayName} Verification"
                  },
                  style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              Text(
                text = currentUrl,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }

            IconButton(
              onClick = {
                haptics.click()
                if (rendererUnavailable) {
                  rendererUnavailable = false
                  statusText = "Reloading verification page…"
                  webViewGeneration += 1
                } else {
                  runCatching { webViewRef?.reload() }
                }
              },
            ) {
              Icon(Icons.Filled.Refresh, contentDescription = "Reload page")
            }

            FilledTonalButton(
              onClick = {
                haptics.confirm()
                captureAndFinishManual()
              },
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier.testTag("webview_done_button"),
            ) {
              Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("Use")
            }
          }

          // Live status pill banner
          Surface(
            color = if (verified) AccentMint.copy(alpha = 0.16f)
            else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = if (verified) AccentMint else MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
              )
              if (notEligibleNotice) {
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                  onClick = { captureAndFinishManual() },
                  shape = RoundedCornerShape(12.dp),
                ) {
                  Text("Use E-Hentai", style = MaterialTheme.typography.labelSmall)
                }
              }
            }
          }

          if (loadProgress in 1..99 && !rendererUnavailable) {
            LinearProgressIndicator(
              progress = { loadProgress / 100f },
              modifier = Modifier
                .fillMaxWidth()
                .height(3.dp),
            )
          }
        }
      }

      // Embedded WebView or instant browser/cookie fallback if device WebView renderer stops
      Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
        if (rendererUnavailable) {
          Column(
            modifier = Modifier
              .fillMaxSize()
              .verticalScroll(rememberScrollState())
              .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Icon(
              imageVector = Icons.Filled.WarningAmber,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.error,
              modifier = Modifier.size(44.dp),
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
              text = "In-App WebView Renderer Stopped",
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
              textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
              text = "Your device's Chromium WebView renderer closed while loading ${request.source.displayName}. You can retry, open the site in your browser, paste a cf_clearance cookie below, or switch to E-Hentai / Hitomi.la.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(18.dp))

            OutlinedTextField(
              value = manualCookieInput,
              onValueChange = { manualCookieInput = it },
              label = { Text("Paste Cookie (cf_clearance=... or ipb_member_id=...)") },
              singleLine = false,
              maxLines = 3,
              shape = RoundedCornerShape(16.dp),
              modifier = Modifier
                .fillMaxWidth()
                .testTag("webview_manual_cookie_input"),
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Button(
                onClick = {
                  haptics.confirm()
                  captureAndFinishManual()
                },
                enabled = manualCookieInput.isNotBlank(),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                  .weight(1f)
                  .height(48.dp),
              ) {
                Text("Apply Cookie")
              }
              FilledTonalButton(
                onClick = {
                  haptics.click()
                  runCatching {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(request.targetUrl))
                    context.startActivity(intent)
                  }
                },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                  .weight(1f)
                  .height(48.dp),
              ) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Browser")
              }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
              OutlinedButton(
                onClick = {
                  haptics.click()
                  rendererUnavailable = false
                  statusText = "Reloading verification page…"
                  webViewGeneration += 1
                },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.testTag("webview_retry_safe_mode"),
              ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Retry WebView")
              }
              OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(16.dp),
              ) {
                Text("Close")
              }
            }
          }
        } else {
          key(request.targetUrl, webViewGeneration) {
            AndroidView(
              factory = { ctx ->
                WebView(ctx).apply {
                  layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                  )
                  // Software rasterizer avoids DRM rendernode GPU crashes in software/emulator environments
                  setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                  }
                  settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    @Suppress("DEPRECATION")
                    databaseEnabled = false
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    builtInZoomControls = true
                    displayZoomControls = false
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    allowFileAccess = false
                    allowContentAccess = false
                    setGeolocationEnabled(false)
                    mediaPlaybackRequiresUserGesture = true
                    javaScriptCanOpenWindowsAutomatically = false
                    setSupportMultipleWindows(false)
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                      safeBrowsingEnabled = false
                    }
                    // Strip "; wv" & "Version/x.x" directly from this WebView's own UA
                    val cleanUa = cleanWebViewUserAgent(userAgentString)
                    userAgentString = cleanUa
                    cleanedBrowserUa = cleanUa
                  }

                  runCatching {
                    val cm = CookieManager.getInstance()
                    cm.setAcceptCookie(true)
                    cm.setAcceptThirdPartyCookies(this, true)
                  }

                  webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                      loadProgress = newProgress
                    }

                    override fun onReceivedTitle(view: WebView?, title: String?) {
                      if (!title.isNullOrBlank()) pageTitle = title
                    }
                  }

                  webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                      view: WebView?,
                      req: WebResourceRequest?,
                    ): Boolean {
                      val scheme = req?.url?.scheme?.lowercase().orEmpty()
                      return scheme.isNotBlank() &&
                        scheme != "http" &&
                        scheme != "https" &&
                        scheme != "about" &&
                        scheme != "data" &&
                        scheme != "blob"
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                      if (!url.isNullOrBlank()) currentUrl = url
                      if (!view?.title.isNullOrBlank()) pageTitle = view?.title.orEmpty()
                      safeFlushCookies()
                    }

                    override fun onRenderProcessGone(
                      view: WebView?,
                      detail: RenderProcessGoneDetail?,
                    ): Boolean {
                      if (webViewRef === view) {
                        webViewRef = null
                      }
                      safeDestroyWebView(view, rendererAlreadyGone = true)
                      statusText = "WebView renderer stopped. Paste cookie, open browser, or retry."
                      rendererUnavailable = true
                      return true
                    }
                  }

                  webViewRef = this
                  loadUrl(
                    currentUrl.ifBlank { request.targetUrl },
                    mapOf("X-Requested-With" to ""),
                  )
                }
              },
              onRelease = { wv ->
                if (webViewRef === wv) {
                  webViewRef = null
                }
                safeDestroyWebView(wv, rendererAlreadyGone = false)
              },
              modifier = Modifier.fillMaxSize(),
            )
          }
        }
      }
    }
  }
}

private const val TAG_WEBVIEW_DESTROYED = "mhentai_wv_destroyed"

/**
 * Removes Android WebView's "; wv" and "Version/4.0" bot-detection markers from the engine UA.
 */
private fun cleanWebViewUserAgent(raw: String?): String {
  val source = raw?.takeIf { it.isNotBlank() } ?: Gallery.DEFAULT_USER_AGENT
  val cleaned = source
    .replace("; wv)", ")")
    .replace("; wv;", ";")
    .replace(Regex("""Version/\d+\.\d+\s*"""), "")
    .replace(Regex("""\s{2,}"""), " ")
    .trim()
  return cleaned.ifBlank { Gallery.DEFAULT_USER_AGENT }
}

private fun safeDestroyWebView(webView: WebView?, rendererAlreadyGone: Boolean) {
  if (webView == null) return
  if (webView.tag == TAG_WEBVIEW_DESTROYED) return
  webView.tag = TAG_WEBVIEW_DESTROYED
  runCatching {
    (webView.parent as? ViewGroup)?.removeView(webView)
    if (!rendererAlreadyGone) {
      webView.stopLoading()
      webView.onPause()
      webView.webChromeClient = null
      webView.removeAllViews()
    }
    webView.destroy()
  }
}

private fun extractCookieValue(cookieHeader: String, key: String): String {
  if (cookieHeader.isBlank()) return ""
  return cookieHeader.split(";")
    .map { it.trim() }
    .firstOrNull { it.startsWith("$key=", ignoreCase = true) }
    ?.substringAfter("=")
    ?.trim()
    .orEmpty()
}

private fun mergeCookies(vararg headers: String): String {
  val map = linkedMapOf<String, String>()
  headers.forEach { header ->
    header.split(";").forEach { part ->
      val trimmed = part.trim()
      val eq = trimmed.indexOf('=')
      if (eq > 0) {
        val k = trimmed.substring(0, eq).trim()
        val v = trimmed.substring(eq + 1).trim()
        if (k.isNotEmpty() && v.isNotEmpty()) {
          map[k] = v
        }
      }
    }
  }
  return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
}

private fun isValidIgneous(value: String): Boolean {
  val clean = value.trim()
  return clean.isNotEmpty() &&
    !clean.equals("mystery", ignoreCase = true) &&
    !clean.equals("null", ignoreCase = true) &&
    !clean.equals("deleted", ignoreCase = true)
}

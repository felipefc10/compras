package pt.felipe.compras.ui

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import pt.felipe.compras.logic.Movement
import pt.felipe.compras.logic.confidentPick
import pt.felipe.compras.logic.eur
import pt.felipe.compras.logic.pickMovement
import java.time.LocalDate

private const val MOVEMENTS = "https://cartaocontinente.pt/AMinhaConta.aspx?MyAccounMenuId=2&MyAccounMenu_SubMenuId=0"
private const val LOGIN = "https://cartaocontinente.pt/IniciarSessao.aspx"
private const val WIDE_JS = """
(function(){
  // The site reads the screen size (P_Resolution) to decide phone/tablet/desktop: report a desktop screen.
  try { for (const [k,v] of [['width',1920],['height',1080],['availWidth',1920],['availHeight',1040]])
    Object.defineProperty(screen, k, {get:()=>v, configurable:true}); } catch(e) {}
  document.cookie='P_Resolution=1920x1080;path=/';
  document.cookie='DEVICE_TYPE=desktop;path=/';
  const fix=()=>document.querySelectorAll('meta[name=viewport]').forEach(m=>{ if(m.content.indexOf('width=1600')<0) m.content='width=1600'; });
  new MutationObserver(fix).observe(document.documentElement,{childList:true,subtree:true});
  fix();
})();
"""
/**
 * Opens the site's sign-in (a login.continente.pt frame the page shows in a pop-up) and makes that frame fill the
 * screen at phone size. The site's own script fails to size the frame here, leaving it 0 px tall.
 */
private const val OPEN_LOGIN_JS = """
(async function(){
  const find=()=>document.querySelector('iframe[src*="login.continente.pt"]');
  if (window.__comprasLogin) return; window.__comprasLogin=true;
  // The page opens the sign-in by itself shortly after loading; clicking too would close it again.
  for (let k=0;k<48 && !find();k++) await new Promise(r=>setTimeout(r,250));
  if (!find()) {
    [...document.querySelectorAll('a')].find(a=>/INICIAR SESS/i.test(a.textContent))?.click();
    for (let k=0;k<40 && !find();k++) await new Promise(r=>setTimeout(r,250));
  }
  const f=find(); if(!f) return;
  const fit=()=>{
    const z=innerWidth/420; // lay the form out 420 px wide (a phone), then scale it to the screen
    Object.assign(f.style,{position:'fixed',left:'0',top:'0',width:'420px',height:(innerHeight/z)+'px',transform:'scale('+z+')',
      transformOrigin:'0 0',zIndex:'2147483647',background:'#fff',border:'0',display:'block',visibility:'visible',opacity:'1'});
    document.documentElement.style.overflow='hidden';
  };
  fit(); addEventListener('resize',fit); setInterval(fit,1000);
})();
"""
private const val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"

/** Reads the purchase list in "Movimentos" (date, value, whether a digital receipt exists). */
private val LIST_JS = """
(async function(){
  const pt={jan:0,fev:1,mar:2,abr:3,mai:4,jun:5,jul:6,ago:7,set:8,out:9,nov:10,dez:11};
  for (let k=0;k<30 && !document.querySelector('.Movement-item');k++) await new Promise(r=>setTimeout(r,300));
  const els=[...document.querySelectorAll('.Movement-item')];
  if (!els.length) {
    const t=document.body ? document.body.innerText : '';
    ComprasCC.error(/OLÁ,/i.test(t) ? 'empty' : 'login'); return;
  }
  const rows=els.map((el,i)=>{
    const s=[...el.querySelectorAll('span.transation-text')].map(x=>x.textContent.trim());
    const d=(s[1]||'').split(' ');
    const m=pt[(d[1]||'').toLowerCase().slice(0,3)];
    const date=d[2]+'-'+String((m??0)+1).padStart(2,'0')+'-'+String(+d[0]).padStart(2,'0');
    return {i, brand:s[0]||'', date, value:parseFloat((s[2]||'0').replace(/[^\d,]/g,'').replace(',','.'))||0,
            invoice: !!el.querySelector('.ic-fatura-eletronica')};
  });
  ComprasCC.rows(JSON.stringify(rows));
})();
""".trimIndent()

/** Opens one purchase's digital receipt, catches the PDF link in the site's reply, downloads it, and hands it over. */
private fun fetchJs(i: Int) = """
(async function(){
  try {
    let link=null; const send=XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.send=function(...a){ this.addEventListener('load',()=>{ const m=(this.responseText||'').match(/GetPDFScreen\.aspx\?Token=[0-9a-f]+/); if(m) link=m[0]; }); return send.apply(this,a); };
    const el=document.querySelectorAll('.Movement-item')[$i];
    el.querySelector('.ic-fatura-eletronica').closest('a').click();
    for (let k=0;k<40 && !link;k++) await new Promise(r=>setTimeout(r,300));
    XMLHttpRequest.prototype.send=send;
    if (!link) { ComprasCC.error('nopdf'); return; }
    const blob=await (await fetch('/CartaoContinentePDFGateway/'+link)).blob();
    const fr=new FileReader();
    fr.onload=()=>ComprasCC.pdf(String(fr.result).split(',')[1]);
    fr.readAsDataURL(blob);
  } catch(e) { ComprasCC.error('nopdf'); }
})();
""".trimIndent()

/** While on the login page: tells the app once the account is open. */
private val LOGGED_IN_JS = """
(function(){ const iv=setInterval(()=>{ if(/OLÁ,/i.test(document.body ? document.body.innerText : '')){ clearInterval(iv); ComprasCC.loggedIn(); } }, 1500); })();
""".trimIndent()

private sealed interface Step {
    data class Working(val message: String) : Step
    data object Login : Step
    data class Choose(val list: List<Movement>, val suggested: Movement?) : Step
    data class Problem(val message: String) : Step
}

/**
 * Gets a Continente digital receipt by itself: opens Cartão Continente "Movimentos" in a hidden page (your session
 * stays in this phone's WebView), picks the purchase from [day] closest to [amount], downloads its receipt PDF and
 * calls [onPdf]. You only see the site if you need to sign in, or to choose when the pick isn't clear.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ContinenteFetch(amount: Double?, onPdf: (ByteArray, Movement) -> Unit, onClose: () -> Unit) {
    val p = LocalPalette.current
    val day = remember { LocalDate.now().toString() }
    var step by remember { mutableStateOf<Step>(Step.Working("A abrir o Cartão Continente…")) }
    var web by remember { mutableStateOf<WebView?>(null) }
    var picked by remember { mutableStateOf<Movement?>(null) }
    var loginTries by remember { mutableStateOf(0) }
    val main = remember { Handler(Looper.getMainLooper()) }

    fun fetch(m: Movement) {
        picked = m
        step = Step.Working("A buscar o talão de ${shortDay(m.date)} (${eur(m.value)})…")
        web?.evaluateJavascript(fetchJs(m.index), null)
    }

    BackHandler { onClose() }
    Box(Modifier.fillMaxSize().zIndex(10f).background(p.surface).statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = "Fechar", tint = p.ink) }
                Column(Modifier.weight(1f)) {
                    Text("Talão do Cartão Continente", color = p.ink, fontWeight = FontWeight.Bold)
                    Text(
                        if (step == Step.Login) "Entra na tua conta. Fica guardada neste telemóvel." else "Vai buscar sozinho o talão digital da compra",
                        color = p.muted, fontSize = 12.sp,
                    )
                }
            }
            HorizontalDivider(color = p.line)
            Box(Modifier.weight(1f)) {
                AndroidView(
                    factory = { c ->
                        if (pt.felipe.compras.BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
                        WebView(c).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            // On phones the site swaps the account pages for an "install our app" page: ask for the desktop site.
                            settings.userAgentString = DESKTOP_UA
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            // The site measures the window and calls narrow screens "tablet", then hides sign-in and
                            // pushes its app. Lay pages out 1600 px wide (zoomed to fit) before the site's scripts run.
                            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) {
                                androidx.webkit.WebViewCompat.addDocumentStartJavaScript(this, WIDE_JS, setOf("https://cartaocontinente.pt"))
                            }
                            CookieManager.getInstance().setCookie("https://cartaocontinente.pt", "DEVICE_TYPE=desktop; path=/")
                            CookieManager.getInstance().setCookie("https://cartaocontinente.pt", "P_Resolution=1920x1080; path=/")
                            CookieManager.getInstance().setAcceptCookie(true)
                            // The sign-in form is a login.continente.pt frame inside the page: it needs its own cookies.
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            addJavascriptInterface(object {
                                @JavascriptInterface fun rows(json: String) = main.post {
                                    val list = runCatching {
                                        Json.parseToJsonElement(json).jsonArray.map { e ->
                                            val o = e.jsonObject
                                            Movement(o["i"]!!.jsonPrimitive.int, o["brand"]!!.jsonPrimitive.content, o["date"]!!.jsonPrimitive.content,
                                                o["value"]!!.jsonPrimitive.double, o["invoice"]!!.jsonPrimitive.boolean)
                                        }
                                    }.getOrDefault(emptyList())
                                    val best = pickMovement(list, day, amount)
                                    when {
                                        best == null -> step = Step.Problem("Ainda não há talões digitais na conta. O talão costuma aparecer pouco depois da compra; tenta mais tarde.")
                                        confidentPick(best, day, amount) -> fetch(best)
                                        else -> step = Step.Choose(list.filter { it.hasInvoice }, best)
                                    }
                                }
                                @JavascriptInterface fun pdf(b64: String) = main.post {
                                    val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
                                    val m = picked
                                    if (bytes == null || m == null || bytes.size < 100) step = Step.Problem("Não foi possível descarregar o talão. Tenta outra vez.")
                                    else onPdf(bytes, m)
                                }
                                @JavascriptInterface fun error(code: String) = main.post {
                                    when (code) {
                                        // Not signed in: show the login page (once; after that let the person sign in in peace).
                                        "login" -> { step = Step.Login; if (loginTries++ < 1) web?.loadUrl(LOGIN) }
                                        "empty" -> step = Step.Problem("Não há compras em Movimentos.")
                                        else -> step = Step.Problem("Esta compra ainda não tem talão digital. Tenta mais tarde.")
                                    }
                                }
                                @JavascriptInterface fun loggedIn() = main.post {
                                    CookieManager.getInstance().flush()
                                    step = Step.Working("A ler as compras…")
                                    web?.loadUrl(MOVEMENTS)
                                }
                            }, "ComprasCC")
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView, url: String) {
                                    when {
                                        // Signed in and on the account pages: read the purchases.
                                        url.contains("AMinhaConta", true) -> {
                                            step = Step.Working("A ler as compras…")
                                            view.evaluateJavascript(LIST_JS, null)
                                        }
                                        url.contains("IniciarSessao", true) -> {
                                            if (step !is Step.Login) step = Step.Login
                                            view.evaluateJavascript(OPEN_LOGIN_JS, null)
                                            view.evaluateJavascript(LOGGED_IN_JS, null)
                                        }
                                        // Any other page while signing in (the site moves around): watch for "Olá, …".
                                        step is Step.Login -> view.evaluateJavascript(LOGGED_IN_JS, null)
                                    }
                                }
                            }
                            loadUrl(MOVEMENTS)
                            web = this
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                // The site stays hidden unless you need to sign in.
                if (step != Step.Login) Column(
                    Modifier.fillMaxSize().background(p.surface).padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when (val s = step) {
                        is Step.Working -> {
                            CircularProgressIndicator(color = p.act, modifier = Modifier.padding(top = 40.dp, bottom = 16.dp))
                            Text(s.message, color = p.ink)
                        }
                        is Step.Problem -> Text(s.message, color = p.ink, modifier = Modifier.padding(top = 40.dp))
                        is Step.Choose -> {
                            Text("QUAL COMPRA?", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp, color = p.ink, modifier = Modifier.fillMaxWidth())
                            Text(
                                if (amount != null) "Não há uma compra de hoje com um valor perto de ${eur(amount)}. Escolhe qual importar." else "Escolhe a compra cujo talão queres importar.",
                                color = p.muted, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 12.dp),
                            )
                            for (m in s.list.take(12)) Row(
                                Modifier.fillMaxWidth().padding(bottom = 8.dp).heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp))
                                    .border(if (m == s.suggested) 2.dp else 1.dp, if (m == s.suggested) p.act else p.line, RoundedCornerShape(12.dp))
                                    .clickable(role = Role.Button) { fetch(m) }.padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("${shortDay(m.date)} · ${m.brand}", color = p.ink, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                Text(eur(m.value), color = p.ink, fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                            }
                        }
                        Step.Login -> Unit
                    }
                }
            }
        }
    }
}

private fun shortDay(iso: String): String = runCatching {
    val d = LocalDate.parse(iso)
    val m = listOf("jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out", "nov", "dez")[d.monthValue - 1]
    "${d.dayOfMonth} $m"
}.getOrDefault(iso)

package com.jvssobrinho.paineldemandas;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintManager;
import android.util.Base64;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.Toast;

import java.io.OutputStream;

/**
 * Abre o Painel de Demandas (GitHub Pages) numa tela cheia, como um app.
 * Tudo roda na própria página; aqui só ficam as pontes que o WebView não tem
 * sozinho: escolher arquivos, salvar arquivos, imprimir/PDF e abrir links de
 * outros apps (WhatsApp, agenda).
 */
public class MainActivity extends Activity {

    static final String BASE = "https://jvssobrinho.github.io/painel-demandas/";
    static final String HOST = "jvssobrinho.github.io";

    private static final int REQ_ARQUIVO = 1;
    private static final int REQ_SALVAR = 2;

    private WebView web;
    private ProgressBar barra;
    private ValueCallback<Uri[]> escolha;
    private byte[] pendente;
    private volatile String urlAtual = BASE;

    @Override
    protected void onCreate(Bundle salvo) {
        super.onCreate(salvo);
        FrameLayout raiz = new FrameLayout(this);
        web = new WebView(this);
        raiz.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        barra = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        barra.setMax(100);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (4 * getResources().getDisplayMetrics().density));
        raiz.addView(barra, lp);
        setContentView(raiz);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        // Tira a marca "; wv" para os sites (ex.: login do Dropbox) tratarem como o Chrome.
        s.setUserAgentString(s.getUserAgentString().replace("; wv)", ")") + " PainelDemandasApp/1.1");

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);

        web.addJavascriptInterface(new Ponte(), "PainelApp");
        web.setWebViewClient(new Cliente());
        web.setWebChromeClient(new Cromo());

        if (!voltaDoLogin(getIntent())
                && (salvo == null || web.restoreState(salvo) == null)) {
            web.loadUrl(BASE);
        }
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        voltaDoLogin(i);
    }

    /** paineldemandas://login?code=...&state=app.XXX -> abre o painel com ?code=...&state=XXX */
    boolean voltaDoLogin(Intent i) {
        Uri d = i == null ? null : i.getData();
        if (d == null || !"paineldemandas".equals(d.getScheme())) return false;
        Uri.Builder b = Uri.parse(BASE).buildUpon();
        for (String k : d.getQueryParameterNames()) {
            String v = d.getQueryParameter(k);
            if (v == null) continue;
            if (k.equals("state") && v.startsWith("app.")) v = v.substring(4);
            b.appendQueryParameter(k, v);
        }
        web.loadUrl(b.build().toString());
        return true;
    }

    /** O Dropbox não aceita o login dentro do app: abre no Chrome (aba do Chrome). */
    static boolean ehLoginDropbox(Uri u) {
        String h = u.getHost() == null ? "" : u.getHost().toLowerCase();
        String p = u.getPath() == null ? "" : u.getPath();
        return (h.equals("www.dropbox.com") || h.equals("dropbox.com")) && p.startsWith("/oauth2/authorize");
    }

    void abrirLoginNoChrome(Uri u) {
        Uri.Builder b = u.buildUpon().clearQuery();
        for (String k : u.getQueryParameterNames()) {
            String v = u.getQueryParameter(k);
            if (v == null) continue;
            if (k.equals("state") && !v.startsWith("app.")) v = "app." + v;
            b.appendQueryParameter(k, v);
        }
        Intent i = new Intent(Intent.ACTION_VIEW, b.build());
        Bundle extras = new Bundle();
        extras.putBinder("android.support.customtabs.extra.SESSION", null); // aba do Chrome (Custom Tab)
        i.putExtras(extras);
        i.putExtra("android.support.customtabs.extra.TOOLBAR_COLOR", 0xFF1D6FA8);
        i.setPackage("com.android.chrome");
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            i.setPackage(null); // sem Chrome: usa o navegador padrão
            try {
                startActivity(i);
            } catch (ActivityNotFoundException e2) {
                Toast.makeText(this, "Instale o Chrome para entrar no Dropbox.", Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onPause() {
        super.onPause();
        CookieManager.getInstance().flush();
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else moveTaskToBack(true);
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            ((ViewGroup) web.getParent()).removeView(web);
            web.destroy();
        }
        super.onDestroy();
    }

    // ---------- links ----------

    static boolean ficaNoApp(Uri u) {
        String h = u.getHost();
        if (h == null) return false;
        h = h.toLowerCase();
        return h.equals(HOST)
                || h.equals("dropbox.com") || h.endsWith(".dropbox.com")
                || h.endsWith(".dropboxapi.com")
                || h.equals("accounts.google.com") || h.equals("appleid.apple.com");
    }

    void abrirFora(Uri u) {
        String h = u.getHost() == null ? "" : u.getHost().toLowerCase();
        // web.whatsapp.com não abre o app no celular; api.whatsapp.com abre.
        if (h.equals("web.whatsapp.com")) {
            u = u.buildUpon().authority("api.whatsapp.com").build();
        }
        try {
            Intent i;
            if ("intent".equals(u.getScheme())) {
                i = Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME);
                i.addCategory(Intent.CATEGORY_BROWSABLE);
                i.setComponent(null);
                i.setSelector(null);
            } else {
                i = new Intent(Intent.ACTION_VIEW, u);
            }
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Nenhum app para abrir este link.", Toast.LENGTH_SHORT).show();
        }
    }

    class Cliente extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView v, String url) {
            Uri u = Uri.parse(url);
            String sc = u.getScheme() == null ? "" : u.getScheme().toLowerCase();
            if (ehLoginDropbox(u)) {
                abrirLoginNoChrome(u);
                return true;
            }
            if ((sc.equals("https") || sc.equals("http")) && ficaNoApp(u)) return false;
            if (sc.equals("about") || sc.equals("data") || sc.equals("blob") || sc.equals("javascript")) return false;
            abrirFora(u);
            return true;
        }

        @Override
        public void onPageStarted(WebView v, String url, Bitmap fav) {
            urlAtual = url;
            barra.setVisibility(View.VISIBLE);
        }

        @Override
        public void doUpdateVisitedHistory(WebView v, String url, boolean recarga) {
            urlAtual = url;
        }

        @Override
        public void onPageFinished(WebView v, String url) {
            urlAtual = url;
            barra.setVisibility(View.GONE);
            CookieManager.getInstance().flush();
        }

        @Override
        public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError err) {
            if (req.isForMainFrame()) semInternet(v);
        }

        @Override
        @SuppressWarnings("deprecation")
        public void onReceivedError(WebView v, int code, String desc, String url) {
            if (url != null && url.equals(v.getUrl())) semInternet(v);
        }
    }

    void semInternet(WebView v) {
        String html = "<!doctype html><html><head><meta name=viewport content='width=device-width,initial-scale=1'>"
                + "<style>body{font-family:sans-serif;background:#4fb3e8;color:#0b2236;display:flex;align-items:center;"
                + "justify-content:center;height:100vh;margin:0;text-align:center}div{padding:24px}"
                + "a{display:inline-block;margin-top:16px;background:#0b2236;color:#fff;padding:12px 22px;border-radius:10px;"
                + "text-decoration:none;font-weight:600}</style></head><body><div><h2>Sem conexão</h2>"
                + "<p>O painel precisa de internet para abrir.<br>Confira o Wi-Fi ou os dados móveis.</p>"
                + "<a href='" + BASE + "'>Tentar de novo</a></div></body></html>";
        v.loadDataWithBaseURL("about:blank", html, "text/html", "utf-8", null);
    }

    class Cromo extends WebChromeClient {
        @Override
        public void onProgressChanged(WebView v, int p) {
            barra.setProgress(p);
            barra.setVisibility(p < 100 ? View.VISIBLE : View.GONE);
        }

        @Override
        public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
            if (escolha != null) escolha.onReceiveValue(null);
            escolha = cb;
            Intent i = params.createIntent();
            if (params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) {
                i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            }
            // O seletor do .txt/.zip/.json fica mais fácil com "qualquer arquivo".
            String[] tipos = params.getAcceptTypes();
            boolean soImagem = tipos != null && tipos.length > 0;
            if (tipos != null) for (String t : tipos) if (!t.startsWith("image/")) soImagem = false;
            if (!soImagem) i.setType("*/*");
            try {
                startActivityForResult(Intent.createChooser(i, "Escolher arquivo"), REQ_ARQUIVO);
            } catch (ActivityNotFoundException e) {
                escolha = null;
                Toast.makeText(MainActivity.this, "Não achei um app de arquivos.", Toast.LENGTH_SHORT).show();
                return false;
            }
            return true;
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ_ARQUIVO) {
            if (escolha == null) return;
            Uri[] r = null;
            if (res == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    int n = data.getClipData().getItemCount();
                    r = new Uri[n];
                    for (int k = 0; k < n; k++) r[k] = data.getClipData().getItemAt(k).getUri();
                } else if (data.getData() != null) {
                    r = new Uri[]{data.getData()};
                }
            }
            escolha.onReceiveValue(r);
            escolha = null;
        } else if (req == REQ_SALVAR) {
            byte[] b = pendente;
            pendente = null;
            if (res != RESULT_OK || data == null || data.getData() == null || b == null) return;
            try (OutputStream os = getContentResolver().openOutputStream(data.getData())) {
                os.write(b);
                Toast.makeText(this, "Arquivo salvo.", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "Não consegui salvar o arquivo.", Toast.LENGTH_LONG).show();
            }
        } else {
            super.onActivityResult(req, res, data);
        }
    }

    // ---------- ponte com a página ----------

    boolean doPainel() {
        Uri u = Uri.parse(urlAtual == null ? "" : urlAtual);
        return "https".equals(u.getScheme()) && HOST.equals(u.getHost());
    }

    class Ponte {
        @JavascriptInterface
        public String versao() {
            return "1.1";
        }

        @JavascriptInterface
        public void imprimir(final String titulo) {
            if (!doPainel()) return;
            runOnUiThread(new Runnable() {
                public void run() {
                    String nome = (titulo == null || titulo.isEmpty()) ? "Relatorio" : titulo;
                    PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
                    PrintDocumentAdapter ad = web.createPrintDocumentAdapter(nome);
                    pm.print(nome, ad, new PrintAttributes.Builder()
                            .setMediaSize(PrintAttributes.MediaSize.ISO_A4).build());
                }
            });
        }

        @JavascriptInterface
        public void salvar(final String nome, final String tipo, String base64) {
            if (!doPainel()) return;
            final byte[] b;
            try {
                b = Base64.decode(base64, Base64.DEFAULT);
            } catch (Exception e) {
                return;
            }
            runOnUiThread(new Runnable() {
                public void run() {
                    pendente = b;
                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType(tipo == null || tipo.isEmpty() ? "application/octet-stream" : tipo);
                    i.putExtra(Intent.EXTRA_TITLE, nome == null ? "arquivo" : nome);
                    try {
                        startActivityForResult(i, REQ_SALVAR);
                    } catch (ActivityNotFoundException e) {
                        pendente = null;
                        Toast.makeText(MainActivity.this, "Não achei onde salvar.", Toast.LENGTH_SHORT).show();
                    }
                }
            });
        }
    }
}

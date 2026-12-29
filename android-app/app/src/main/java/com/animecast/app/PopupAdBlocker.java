package com.animecast.app;

import android.net.Uri;
import android.webkit.WebView;

import java.util.Locale;

/**
 * Protección independiente para pop-ups, pop-unders y redirecciones publicitarias.
 * No sustituye el filtro general de anuncios ni puede quitar anuncios incrustados
 * dentro del propio flujo de video.
 */
public final class PopupAdBlocker {
    private static final String[] HOSTS = {
        "popads.net", "popcash.net", "propellerads.com", "onclickads.net",
        "clickadu.com", "ad-maven.com", "admaven.com", "zeroredirect.com",
        "redirect.zone", "pushhouse.com", "pushwelcome.com", "trafficstars.com",
        "exoclick.com", "juicyads.com", "hilltopads.net"
    };

    private PopupAdBlocker() {}

    public static boolean blockNewWindow() {
        return false;
    }

    public static boolean shouldBlock(String address) {
        if (address == null || address.trim().isEmpty()) return false;
        String lower = address.toLowerCase(Locale.ROOT);
        try {
            String host = Uri.parse(address).getHost();
            if (host != null) {
                host = host.toLowerCase(Locale.ROOT);
                for (String domain : HOSTS) {
                    if (host.equals(domain) || host.endsWith("." + domain)) return true;
                }
            }
        } catch (Exception ignored) {}

        return lower.contains("/popunder/")
            || lower.contains("/pop-under/")
            || lower.contains("/popup/")
            || lower.contains("/pop-up/")
            || lower.contains("/redirect-ad/")
            || lower.contains("target=_blank&ad");
    }

    public static void install(WebView web) {
        if (web == null) return;
        String js = "(function(){"
            + "if(window.__animeCastPopupGuard)return;window.__animeCastPopupGuard=true;"
            + "try{window.open=function(){return null;};}catch(e){}"
            + "try{window.onbeforeunload=null;}catch(e){}"
            + "document.addEventListener('click',function(ev){"
            + "var a=ev.target&&ev.target.closest?ev.target.closest('a'):null;"
            + "if(!a)return;"
            + "var target=(a.getAttribute('target')||'').toLowerCase();"
            + "var href=a.href||'';"
            + "if(target==='_blank' && href){ev.preventDefault();ev.stopImmediatePropagation();return false;}"
            + "},true);"
            + "})();";
        web.evaluateJavascript(js, null);
    }
}

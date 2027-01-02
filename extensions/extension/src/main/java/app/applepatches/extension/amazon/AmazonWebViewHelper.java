package app.applepatches.extension.amazon;

import android.os.Build;
import android.webkit.WebSettings;
import android.webkit.WebView;

public final class AmazonWebViewHelper {
    static final int DARK_BG_COLOR = 0xFF0F1111;

    private static final String STYLE_ID = "applepatches-amazon-dark";

    static final String DARK_MODE_CSS = ""
            + ":root,html,body{"
            + "color-scheme:dark!important;"
            + "background-color:#0F1111!important;"
            + "color:#F0F2F2!important;"
            + "}"
            + "body,#a-page,#pageContent,#dp,#dp-container,#search,.s-main-slot,"
            + ".s-desktop-width-max,#nav-main,#gw-card-layout,"
            + ".a-container,.a-section-bg-white,.celwidget"
            + "{background-color:#0F1111!important;color:#F0F2F2!important;}"
            + "#navbar-main,#nav-belt,#nav-subnav,.nav-sprite-v1 #nav-belt,"
            + ".nav-mobile,#nav-search-keywords-data-list"
            + "{background-color:#131921!important;color:#F0F2F2!important;}"
            + ".a-box,.a-box-inner,.a-cardui,.a-cardui-body,.a-cardui-header,"
            + ".a-popover-wrapper,.a-popover-inner,.a-popover-header,"
            + ".a-sheet-content,.a-modal-scroller,.a-expander-content,"
            + ".s-card-container,.puis-card-container,.a-carousel-card,"
            + ".a-color-base-background,.a-color-offset-background,"
            + ".a-color-alternate-background,#buybox,#rightCol,#desktop_buybox,"
            + ".a-dropdown-popover,.a-dropdown-item,.a-ws-row .a-section,"
            + "[role=\"dialog\"],[role=\"listbox\"],[role=\"menu\"]"
            + "{background-color:#171B20!important;color:#F0F2F2!important;"
            + "border-color:#2D353E!important;}"
            + "main,article,aside,header,footer,nav,section,table,thead,tbody,tr,th,td"
            + "{border-color:#2D353E!important;}"
            + "hr,.a-divider-inner,.a-divider.a-divider-break::after,"
            + ".a-divider.a-divider-section .a-divider-inner"
            + "{border-color:#2D353E!important;background-color:transparent!important;}"
            + "h1,h2,h3,h4,h5,h6,p,span,li,label,dt,dd,th,td,"
            + ".a-color-base,.a-size-base,.a-size-medium,.a-size-large,"
            + ".a-text-bold,.a-text-normal,.a-price,.a-price-whole,.a-price-fraction,.a-price-symbol"
            + "{color:#F0F2F2;}"
            + ".a-color-secondary,.a-color-tertiary,.a-size-small,.a-size-mini,"
            + ".s-color-subdued,.a-text-strike,.a-price.a-text-price,.a-price.a-text-price span"
            + "{color:#A8B3BD!important;}"
            + ".a-color-price,.a-price-savings,.savingsPercentage"
            + "{color:#FF7A70!important;}"
            + ".a-color-success,#availability .a-color-success"
            + "{color:#52C47A!important;}"
            + "a,.a-link-normal,.a-link-emphasis,.a-color-link"
            + "{color:#6EC1E4!important;}"
            + "a:visited{color:#9AB8D3!important;}"
            + "input,select,textarea,.a-input-text,.a-select,.a-button-dropdown,"
            + "#twotabsearchtextbox,#nav-search-bar-form .nav-search-field"
            + "{background-color:#1F252C!important;color:#F0F2F2!important;"
            + "border-color:#38414B!important;color-scheme:dark!important;}"
            + "input::placeholder,textarea::placeholder{color:#7E8B97!important;}"
            + ".a-button:not(.a-button-primary):not(.a-button-oneclick):not(.a-button-selected),"
            + ".a-button:not(.a-button-primary):not(.a-button-oneclick):not(.a-button-selected) .a-button-inner"
            + "{background-color:#222933!important;background-image:none!important;"
            + "border-color:#38414B!important;color:#F0F2F2!important;box-shadow:none!important;}"
            + ".a-button:not(.a-button-primary):not(.a-button-oneclick):not(.a-button-selected) .a-button-text"
            + "{color:#F0F2F2!important;}"
            + ".a-button-primary .a-button-text,#add-to-cart-button,#buy-now-button,"
            + ".a-button-oneclick .a-button-text"
            + "{color:#0F1111!important;}"
            + ".a-button-selected .a-button-inner"
            + "{border-color:#FF9900!important;background-color:#2A241A!important;}"
            + ".a-button-selected .a-button-text{color:#FFB84D!important;}"
            + "img,picture,video,canvas,svg,.a-icon,.a-icon-star,.a-icon-star-mini"
            + "{filter:none;}"
            + ".s-image,.a-dynamic-image,#landingImage,.imgTagWrapper img"
            + "{border-radius:8px;filter:brightness(0.92)!important;}";

    private static final String DARK_MODE_JS = "(function(){"
            + "var root=document.head||document.documentElement;"
            + "if(!root)return;"
            + "if(!document.querySelector('meta[name=\"color-scheme\"]')){"
            + "var m=document.createElement('meta');"
            + "m.name='color-scheme';m.content='dark';"
            + "root.appendChild(m);"
            + "}"
            + "var s=document.getElementById('" + STYLE_ID + "');"
            + "if(!s){"
            + "s=document.createElement('style');s.id='" + STYLE_ID + "';"
            + "s.textContent=" + jsQuote(DARK_MODE_CSS) + ";"
            + "root.appendChild(s);"
            + "}"
            + "function lum(c){"
            + "if(!c||c==='transparent'||c==='rgba(0, 0, 0, 0)')return null;"
            + "var m=c.match(/rgba?\\((\\d+),\\s*(\\d+),\\s*(\\d+)(?:,\\s*([\\d.]+))?\\)/);"
            + "if(!m)return null;"
            + "var a=m[4]===undefined?1:parseFloat(m[4]);"
            + "if(a<0.35)return null;"
            + "var r=+m[1],g=+m[2],b=+m[3];"
            + "var max=Math.max(r,g,b),min=Math.min(r,g,b);"
            + "return{l:(0.299*r+0.587*g+0.114*b)/255,sat:max===0?0:(max-min)/max};"
            + "}"
            + "function fixNode(el){"
            + "if(!el||el.nodeType!==1)return;"
            + "var tag=el.tagName;"
            + "if(tag==='IMG'||tag==='SVG'||tag==='CANVAS'||tag==='VIDEO'||tag==='PICTURE'||tag==='INPUT'||tag==='SELECT'||tag==='TEXTAREA')return;"
            + "var cs=window.getComputedStyle(el);"
            + "if(!cs)return;"
            + "var bg=lum(cs.backgroundColor);"
            + "if(bg&&bg.l>0.82&&bg.sat<0.18){"
            + "var cls=(typeof el.className==='string')?el.className:'';"
            + "var isCard=cls.indexOf('card')>=0||cls.indexOf('box')>=0||cls.indexOf('popover')>=0||cls.indexOf('sheet')>=0||el.getBoundingClientRect().height<360;"
            + "el.style.setProperty('background-color',isCard?'#171B20':'#0F1111','important');"
            + "}"
            + "var fg=lum(cs.color);"
            + "if(fg&&fg.l<0.28&&fg.sat<0.25){"
            + "var p=el.closest('.a-button-primary,.a-button-oneclick,[data-action*=\"buy\"],#add-to-cart-button,#buy-now-button');"
            + "if(!p)el.style.setProperty('color','#F0F2F2','important');"
            + "}"
            + "}"
            + "function sweep(scope){"
            + "if(!scope||!scope.querySelectorAll)return;"
            + "var nodes=scope.querySelectorAll('[style*=\"background\"],[style*=\"color\"],.a-section,.a-box,.a-row,.celwidget,div');"
            + "var limit=Math.min(nodes.length,600);"
            + "for(var i=0;i<limit;i++)fixNode(nodes[i]);"
            + "}"
            + "sweep(document);"
            + "if(!window.__applepatchesDarkObs&&window.MutationObserver){"
            + "var queue=[],pending=false;"
            + "window.__applepatchesDarkObs=new MutationObserver(function(muts){"
            + "for(var i=0;i<muts.length;i++){"
            + "var added=muts[i].addedNodes;"
            + "for(var j=0;j<added.length&&queue.length<80;j++){"
            + "var n=added[j];"
            + "if(n&&n.nodeType===1)queue.push(n);"
            + "}"
            + "}"
            + "if(pending||!queue.length)return;pending=true;"
            + "setTimeout(function(){"
            + "var batch=queue;queue=[];pending=false;"
            + "for(var k=0;k<batch.length;k++){fixNode(batch[k]);sweep(batch[k]);}"
            + "},120);"
            + "});"
            + "window.__applepatchesDarkObs.observe(document.documentElement,{childList:true,subtree:true});"
            + "}"
            + "})();";

    private AmazonWebViewHelper() {}

    static String jsQuote(String value) {
        return "'" + value.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "") + "'";
    }

    static String buildDarkModeJs() {
        return DARK_MODE_JS;
    }

    public static void prepareWebView(WebView view) {
        if (view == null) return;
        try {
            view.setBackgroundColor(DARK_BG_COLOR);
        } catch (Throwable ignored) {
        }
        try {
            WebSettings settings = view.getSettings();
            if (settings != null && Build.VERSION.SDK_INT >= 33) {
                settings.setAlgorithmicDarkeningAllowed(false);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void enableWebViewDarkMode(WebView view) {
        if (view == null) return;
        prepareWebView(view);
        try {
            view.evaluateJavascript(DARK_MODE_JS, null);
        } catch (Throwable ignored) {
        }
    }
}

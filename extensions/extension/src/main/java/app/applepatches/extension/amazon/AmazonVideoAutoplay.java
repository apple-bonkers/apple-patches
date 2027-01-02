package app.applepatches.extension.amazon;

import android.webkit.WebSettings;
import android.webkit.WebView;

public final class AmazonVideoAutoplay {
    private static final String DISABLE_AUTOPLAY_JS = "(function(){"
            + "if(!window.__applepatchesNoAutoplay){"
            + "window.__applepatchesNoAutoplay=true;"
            + "window.__applepatchesUserGestureAt=0;"
            + "var mark=function(){window.__applepatchesUserGestureAt=Date.now();};"
            + "['click','keydown'].forEach(function(e){"
            + "document.addEventListener(e,mark,true);"
            + "});"
            + "var origPlay=HTMLMediaElement&&HTMLMediaElement.prototype&&HTMLMediaElement.prototype.play;"
            + "if(origPlay){"
            + "HTMLMediaElement.prototype.play=function(){"
            + "if(this.tagName==='VIDEO'&&(Date.now()-window.__applepatchesUserGestureAt>2000)){"
            + "return Promise.reject(new DOMException('Autoplay blocked','NotAllowedError'));"
            + "}"
            + "return origPlay.apply(this,arguments);"
            + "};"
            + "}"
            + "}"
            + "var vids=document.querySelectorAll('video');"
            + "for(var i=0;i<vids.length;i++){"
            + "var v=vids[i];"
            + "v.removeAttribute('autoplay');"
            + "v.autoplay=false;"
            + "if(!v.paused){try{v.pause();}catch(e){}}"
            + "}"
            + "})();";

    private AmazonVideoAutoplay() {}

    public static void prepareWebView(WebView view) {
        if (view == null) return;
        try {
            WebSettings settings = view.getSettings();
            if (settings != null) {
                settings.setMediaPlaybackRequiresUserGesture(true);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void blockAutoplay(WebView view) {
        if (view == null) return;
        prepareWebView(view);
        try {
            view.evaluateJavascript(DISABLE_AUTOPLAY_JS, null);
        } catch (Throwable ignored) {
        }
    }
}

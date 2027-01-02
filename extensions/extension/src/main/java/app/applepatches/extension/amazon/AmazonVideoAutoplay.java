package app.applepatches.extension.amazon;

import android.webkit.WebSettings;
import android.webkit.WebView;

public final class AmazonVideoAutoplay {
    private static final String DISABLE_AUTOPLAY_JS = "(function(){"
            + "if(!window.__applepatchesNoAutoplay){"
            + "window.__applepatchesNoAutoplay=true;"
            + "window.__applepatchesUserGestureAt=0;"
            + "var mark=function(){window.__applepatchesUserGestureAt=Date.now();};"
            + "document.addEventListener('click',mark,true);"
            + "document.addEventListener('keydown',mark,true);"
            + "var opts={capture:true,passive:true};"
            + "var tOn=false,tId=null,tx=0,ty=0,tMoved=false;"
            + "var findTouch=function(list,id){"
            + "if(!list)return null;"
            + "for(var i=0;i<list.length;i++){if(list[i].identifier===id)return list[i];}"
            + "return null;"
            + "};"
            + "document.addEventListener('touchstart',function(e){"
            + "if(!e.touches||e.touches.length!==1){tMoved=true;return;}"
            + "var t=e.touches[0];tOn=true;tId=t.identifier;tx=t.clientX;ty=t.clientY;tMoved=false;"
            + "},opts);"
            + "document.addEventListener('touchmove',function(e){"
            + "if(!tOn||tMoved)return;"
            + "var t=findTouch(e.changedTouches,tId);"
            + "if(t&&(Math.abs(t.clientX-tx)>10||Math.abs(t.clientY-ty)>10)){tMoved=true;}"
            + "},opts);"
            + "document.addEventListener('touchend',function(e){"
            + "if(!tOn)return;"
            + "var t=findTouch(e.changedTouches,tId);"
            + "if(!t)return;"
            + "tOn=false;tId=null;"
            + "if(!tMoved&&Math.abs(t.clientX-tx)<=10&&Math.abs(t.clientY-ty)<=10){mark();}"
            + "},opts);"
            + "document.addEventListener('touchcancel',function(e){"
            + "if(!tOn)return;"
            + "if(findTouch(e.changedTouches,tId)){tOn=false;tId=null;tMoved=true;}"
            + "},opts);"
            + "var pOn=false,pId=null,px=0,py=0,pMoved=false;"
            + "document.addEventListener('pointerdown',function(e){"
            + "if(e.pointerType==='mouse'||e.isPrimary===false)return;"
            + "pOn=true;pId=e.pointerId;px=e.clientX;py=e.clientY;pMoved=false;"
            + "},opts);"
            + "document.addEventListener('pointermove',function(e){"
            + "if(!pOn||pMoved||e.pointerId!==pId)return;"
            + "if(Math.abs(e.clientX-px)>10||Math.abs(e.clientY-py)>10){pMoved=true;}"
            + "},opts);"
            + "document.addEventListener('pointerup',function(e){"
            + "if(!pOn||e.pointerId!==pId)return;"
            + "pOn=false;pId=null;"
            + "if(!pMoved&&Math.abs(e.clientX-px)<=10&&Math.abs(e.clientY-py)<=10){mark();}"
            + "},opts);"
            + "document.addEventListener('pointercancel',function(e){"
            + "if(!pOn||e.pointerId!==pId)return;"
            + "pOn=false;pId=null;pMoved=true;"
            + "},opts);"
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
        try {
            view.evaluateJavascript(DISABLE_AUTOPLAY_JS, null);
        } catch (Throwable ignored) {
        }
    }
}

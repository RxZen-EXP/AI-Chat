package com.nova.app;   /* mettez le package de votre application */

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pont vocal entre la page Nova et le moteur TTS d'Android.
 *
 * La page appelle :
 *   window.NovaTTS.voices()                              -> liste JSON des langues
 *   window.NovaTTS.speak(texte, langue, debit, hauteur, id)
 *   window.NovaTTS.stop()
 *
 * Android répond :
 *   window.NovaTTSBridge.onStart(id)
 *   window.NovaTTSBridge.onEnd(id)
 *   window.NovaTTSBridge.onError(id, code)
 */
public class NovaTTS implements TextToSpeech.OnInitListener {

  private final WebView web;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final List<String[]> langs = new ArrayList<>();
  private TextToSpeech tts;
  private boolean ready = false;

  public NovaTTS(Context context, WebView web) {
    this.web = web;
    this.tts = new TextToSpeech(context.getApplicationContext(), this);
  }

  @Override
  public void onInit(int status) {
    if (status != TextToSpeech.SUCCESS) return;
    ready = true;
    try { tts.setLanguage(Locale.FRANCE); } catch (Exception ignored) {}
    try { tts.setSpeechRate(1.3f); tts.setPitch(1f); } catch (Exception ignored) {}
    try { tts.setOnUtteranceProgressListener(listener); } catch (Exception ignored) {}
    try {
      for (Locale l : tts.getAvailableLanguages()) {
        if (l == null) continue;
        String name = l.getDisplayName();
        langs.add(new String[] { l.toLanguageTag(), name == null ? "" : name });
      }
    } catch (Exception ignored) {}
  }

  private final UtteranceProgressListener listener = new UtteranceProgressListener() {
    @Override public void onStart(String id) { call("onStart", id, null); }
    @Override public void onDone(String id) { call("onEnd", id, null); }
    @Override public void onError(String id) { call("onError", id, "erreur"); }
    @Override public void onError(String id, int code) { call("onError", id, "erreur " + code); }
  };

  @JavascriptInterface
  public String voices() {
    JSONArray arr = new JSONArray();
    for (String[] l : langs) {
      try {
        JSONObject o = new JSONObject();
        o.put("name", l[1]);
        o.put("lang", l[0]);
        o.put("local", true);
        arr.put(o);
      } catch (Exception ignored) {}
    }
    return arr.toString();
  }

  @JavascriptInterface
  public void speak(final String text, final String lang, final String rate,
                    final String pitch, final String id) {
    main.post(new Runnable() {
      @Override public void run() { speakNow(text, lang, rate, pitch, id); }
    });
  }

  @JavascriptInterface
  public void stop() {
    main.post(new Runnable() {
      @Override public void run() {
        try { if (tts != null) tts.stop(); } catch (Exception ignored) {}
      }
    });
  }

  /** À appeler depuis MainActivity.onDestroy(). */
  public void shutdown() {
    try { if (tts != null) { tts.stop(); tts.shutdown(); } } catch (Exception ignored) {}
    tts = null;
  }

  private void speakNow(String text, String lang, String rate, String pitch, String id) {
    if (!ready || tts == null) { call("onError", id, "pas de moteur vocal"); return; }
    try {
      Locale loc = locale(lang);
      if (loc != null) tts.setLanguage(loc);
      tts.setSpeechRate(clamp(rate, 1.3f, 0.5f, 2.5f));
      tts.setPitch(clamp(pitch, 1f, 0.5f, 2f));
      if (Build.VERSION.SDK_INT >= 21) {
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id);
      } else {
        java.util.HashMap<String, String> p = new java.util.HashMap<>();
        p.put(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id);
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, p);
      }
    } catch (Exception e) {
      call("onError", id, "erreur");
    }
  }

  private static Locale locale(String lang) {
    if (lang == null || lang.length() == 0) return Locale.FRANCE;
    try {
      String tag = lang.replace('_', '-');
      if (Build.VERSION.SDK_INT >= 21) {
        Locale l = Locale.forLanguageTag(tag);
        if (l != null && l.getLanguage().length() > 0) return l;
      }
      String[] p = tag.split("-");
      if (p.length >= 2) return new Locale(p[0], p[1]);
      return new Locale(p[0]);
    } catch (Exception e) {
      return Locale.FRANCE;
    }
  }

  private static float clamp(String v, float def, float min, float max) {
    try {
      float f = Float.parseFloat(v);
      if (Float.isNaN(f)) return def;
      return Math.max(min, Math.min(max, f));
    } catch (Exception e) {
      return def;
    }
  }

  private void call(final String fn, final String id, final String why) {
    final String args = "'" + esc(id) + "'" + (why == null ? "" : ",'" + esc(why) + "'");
    final String js = "try{var b=window.NovaTTSBridge;if(b&&b." + fn + ")b." + fn + "(" + args + ");}catch(e){}";
    main.post(new Runnable() {
      @Override public void run() {
        try {
          if (Build.VERSION.SDK_INT >= 19) web.evaluateJavascript(js, null);
          else web.loadUrl("javascript:" + js);
        } catch (Exception ignored) {}
      }
    });
  }

  private static String esc(String s) {
    if (s == null) return "";
    return s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ").replace("\r", " ");
  }
}

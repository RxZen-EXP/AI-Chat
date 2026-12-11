package com.nova.app;   /* mettez le package de votre application */

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pont vocal entre la page Nova et le moteur TTS d'Android.
 *
 * La page appelle :
 *   AndroidTTS.voices()                                  -> liste JSON des voix
 *   AndroidTTS.speak(texte, debit, hauteur)              -> lecture simple
 *   AndroidTTS.speak(texte, langue, debit, hauteur, id)  -> lecture suivie
 *   AndroidTTS.stop()
 *   AndroidTTS.openSettings()                            -> voix Android
 *
 * Android répond :
 *   window.AndroidTTSBridge.onStart(id)
 *   window.AndroidTTSBridge.onEnd(id)
 *   window.AndroidTTSBridge.onError(id, code)
 *
 * Sans voix française installée, la classe ne plante pas : elle prend la
 * langue par défaut du téléphone et la page affiche un message.
 */
public class AndroidTTS implements TextToSpeech.OnInitListener {

  private final Context ctx;
  private final WebView web;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final List<Voice> voices = new ArrayList<>();
  private TextToSpeech tts;
  private Voice frVoice;
  private boolean ready = false;
  private boolean fallbackTried = false;
  private String enginePkg = "";

  public AndroidTTS(Context context, WebView web) {
    this.ctx = context.getApplicationContext();
    this.web = web;
    startEngine(preferSamsung());
  }

  /* La voix Samsung est celle du telephone : c'est le moteur prefere de
     l'utilisateur. S'il n'est pas installe, le moteur par defaut prend le
     relais. Le nom du paquet est "com.samsung.android.tts". */
  private static String preferSamsung() {
    try {
      if (Build.VERSION.SDK_INT >= 14) {
        for (TextToSpeech.EngineInfo e : TextToSpeech.getEngines()) {
          if (e != null && "com.samsung.android.tts".equals(e.name)) return e.name;
        }
      }
    } catch (Exception ignored) {}
    return "";
  }

  private void startEngine(String pkg) {
    enginePkg = pkg == null ? "" : pkg;
    try {
      tts = enginePkg.length() > 0
        ? new TextToSpeech(ctx, this, enginePkg)
        : new TextToSpeech(ctx, this);
    } catch (Exception e) {
      tts = null;
      if (enginePkg.length() > 0 && !fallbackTried) { fallbackTried = true; startEngine(""); }
    }
  }

  @Override
  public void onInit(int status) {
    if (status != TextToSpeech.SUCCESS) {
      /* moteur Samsung absent ou sans donnees : on essaie le moteur par defaut */
      if (!fallbackTried) { fallbackTried = true; startEngine(""); }
      return;
    }
    ready = true;
    try { tts.setOnUtteranceProgressListener(listener); } catch (Exception ignored) {}
    loadVoices();
  }

  private String engineLabel() {
    return enginePkg.indexOf("samsung") >= 0 ? "Samsung" : "Android";
  }

  private final UtteranceProgressListener listener = new UtteranceProgressListener() {
    @Override public void onStart(String id) { call("onStart", id, null); }
    @Override public void onDone(String id) { call("onEnd", id, null); }
    @Override public void onError(String id) { call("onError", id, "erreur"); }
    @Override public void onError(String id, int code) { call("onError", id, "erreur " + code); }
  };

  /* Trie les voix : français d'abord, fr-FR avant les autres pays, hors
     ligne avant réseau, puis la qualité du moteur. */
  private void loadVoices() {
    try {
      if (Build.VERSION.SDK_INT >= 21) {
        Set<Voice> all = tts.getVoices();
        if (all != null) {
          for (Voice v : all) {
            if (v == null || v.getLocale() == null) continue;
            String feats = v.getFeatures() == null ? "" : v.getFeatures().toString();
            if (feats.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) continue;
            voices.add(v);
          }
        }
        Collections.sort(voices, new Comparator<Voice>() {
          @Override public int compare(Voice a, Voice b) { return score(b) - score(a); }
        });
        for (Voice v : voices) {
          if (isFrench(v.getLocale())) { frVoice = v; break; }
        }
        if (frVoice != null) tts.setVoice(frVoice);
        else tts.setLanguage(Locale.FRENCH);
      } else {
        tts.setLanguage(Locale.FRENCH);
      }
      /* un peu plus rapide, mais sans toucher a la hauteur : le moteur
         Samsung garde son timbre et parle plus vite. */
      tts.setSpeechRate(1.4f);
      tts.setPitch(1f);
    } catch (Exception ignored) {}
  }

  private static boolean isFrench(Locale l) {
    if (l == null) return false;
    String lang = l.getLanguage();
    return "fr".equals(lang) || "fra".equals(lang) || "fre".equals(lang);
  }

  @SuppressWarnings("deprecation")
  private static int score(Voice v) {
    int s = 0;
    Locale l = v.getLocale();
    if (isFrench(l)) {
      s += 100;
      if ("FR".equalsIgnoreCase(l.getCountry())) s += 40;
    }
    if (!v.isNetworkConnectionRequired()) s += 20;
    int q = v.getQuality();
    if (q == Voice.QUALITY_VERY_HIGH) s += 16;
    else if (q == Voice.QUALITY_HIGH) s += 12;
    else if (q == Voice.QUALITY_NORMAL) s += 6;
    return s;
  }

  @SuppressWarnings("deprecation")
  private static String quality(Voice v) {
    int q = v.getQuality();
    if (q == Voice.QUALITY_VERY_HIGH) return "qualité très haute";
    if (q == Voice.QUALITY_HIGH) return "qualité haute";
    if (q == Voice.QUALITY_NORMAL) return "qualité normale";
    if (q == Voice.QUALITY_LOW) return "qualité basse";
    if (q == Voice.QUALITY_VERY_LOW) return "qualité très basse";
    return "";
  }

  @JavascriptInterface
  public String voices() {
    JSONArray arr = new JSONArray();
    for (Voice v : voices) {
      try {
        JSONObject o = new JSONObject();
        o.put("name", v.getName());
        o.put("lang", v.getLocale().toLanguageTag());
        o.put("local", !v.isNetworkConnectionRequired());
        o.put("engine", engineLabel());
        String q = quality(v);
        if (q.length() > 0) o.put("quality", q);
        arr.put(o);
      } catch (Exception ignored) {}
    }
    /* moteur ancien : une seule voix, celle de la langue du téléphone */
    if (arr.length() == 0 && ready) {
      try {
        JSONObject o = new JSONObject();
        o.put("name", "Voix du téléphone");
        o.put("lang", "fr-FR");
        o.put("local", true);
        o.put("engine", engineLabel());
        arr.put(o);
      } catch (Exception ignored) {}
    }
    return arr.toString();
  }

  /* Interface courte : speak(texte, débit, hauteur) */
  @JavascriptInterface
  public void speak(final String text, final String rate, final String pitch) {
    main.post(new Runnable() {
      @Override public void run() { speakNow(text, null, rate, pitch, ""); }
    });
  }

  /* Interface suivie : speak(texte, langue, débit, hauteur, id) */
  @JavascriptInterface
  public void speak(final String text, final String lang, final String rate,
                    final String pitch, final String id) {
    main.post(new Runnable() {
      @Override public void run() { speakNow(text, lang, rate, pitch, id == null ? "" : id); }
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

  /* Ouvre l'écran des voix Android, ou l'installation des données vocales
     quand aucune voix française n'est présente. */
  @JavascriptInterface
  public void openSettings() {
    main.post(new Runnable() {
      @Override public void run() {
        try {
          boolean missing = true;
          if (Build.VERSION.SDK_INT >= 21) {
            for (Voice v : voices) { if (isFrench(v.getLocale())) { missing = false; break; } }
          } else {
            missing = false;
          }
          Intent i = missing
            ? new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
            : new Intent("com.android.settings.TTS_SETTINGS");
          i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
          if (ctx.getPackageManager().resolveActivity(i, 0) == null) {
            i = new Intent(android.provider.Settings.ACTION_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
          }
          ctx.startActivity(i);
        } catch (Exception ignored) {}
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
    if (text == null || text.trim().length() == 0) { call("onEnd", id, null); return; }
    try {
      if (lang != null && lang.length() > 0 && Build.VERSION.SDK_INT >= 21) {
        Locale l = Locale.forLanguageTag(lang.replace('_', '-'));
        if (isFrench(l) && frVoice != null) tts.setVoice(frVoice);
        else if (l != null && l.getLanguage().length() > 0) tts.setLanguage(l);
      }
      tts.setSpeechRate(clamp(rate, 1.3f, 0.5f, 2.5f));
      tts.setPitch(clamp(pitch, 1f, 0.5f, 2f));
      if (Build.VERSION.SDK_INT >= 21) {
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id);
      } else {
        HashMap<String, String> p = new HashMap<>();
        p.put(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id);
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, p);
      }
    } catch (Exception e) {
      call("onError", id, "erreur");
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
    final String js = "try{var b=window.AndroidTTSBridge;if(b&&b." + fn + ")b." + fn + "(" + args + ");}catch(e){}";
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

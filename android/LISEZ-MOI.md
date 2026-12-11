# Entendre la voix dans l'APK

## Le problème

Une WebView Android **n'a pas** `speechSynthesis`. La page reste donc muette
si elle compte sur la voix du navigateur. C'est confirmé par MDN et par le
rapport Chromium 40417848.

Deux solutions existent :

1. **Le pont vocal** : l'application donne le moteur TTS d'Android à la page.
   Gratuit, immédiat, hors ligne. C'est ce que font les fichiers de ce dossier.
2. **La voix en ligne** : la page télécharge le son (clé Google ou OpenAI).
   Cela marche déjà dans une WebView, sans rien recompiler.

La page utilise le pont s'il existe. Sinon elle utilise `speechSynthesis`.
Sinon elle passe à la voix en ligne.

## Mettre le pont dans l'application

### 1. Copier le fichier

Copiez `NovaTTS.java` dans
`app/src/main/java/<votre package>/NovaTTS.java`.

Changez la première ligne pour votre package :

```java
package com.nova.app;   // par exemple
```

### 2. Brancher le pont dans MainActivity

Avant `webView.loadUrl(...)` :

```java
WebSettings s = webView.getSettings();
s.setJavaScriptEnabled(true);
s.setMediaPlaybackRequiresUserGesture(false);

webView.addJavascriptInterface(new NovaTTS(this, webView), "NovaTTS");
```

Gardez la référence pour la fermeture :

```java
private NovaTTS novaTts;

// onCreate
novaTts = new NovaTTS(this, webView);
webView.addJavascriptInterface(novaTts, "NovaTTS");

// onDestroy
if (novaTts != null) novaTts.shutdown();
```

### 3. Le manifeste

```xml
<uses-permission android:name="android.permission.INTERNET"/>

<!-- Android 11 et plus : laisser l'application voir le moteur vocal -->
<queries>
  <intent>
    <action android:name="android.intent.action.TTS_SERVICE"/>
  </intent>
</queries>
```

### 4. Recompiler l'APK

Installez l'APK. Ouvrez Réglages → Voix → « Actualiser les voix ».
La liste montre les langues du moteur Android.
Choisissez le français, puis « Tester la voix ».

## Le contrat entre la page et l'application

La page appelle :

| Appel | Rôle |
| --- | --- |
| `NovaTTS.voices()` | liste JSON `[{name, lang, local}]` |
| `NovaTTS.speak(texte, langue, débit, hauteur, id)` | lit une phrase |
| `NovaTTS.stop()` | arrête la lecture |

L'application répond :

| Appel | Rôle |
| --- | --- |
| `window.NovaTTSBridge.onStart(id)` | la phrase commence |
| `window.NovaTTSBridge.onEnd(id)` | la phrase est finie, la page enchaine |
| `window.NovaTTSBridge.onError(id, code)` | échec, la page affiche un message |

Le nom du pont dans la page est `NovaTTS`. `AndroidTTS` marche aussi.

## Si vous ne pouvez pas recompiler l'APK

Mettez « Moteur vocal » sur **Voix en ligne (clé API)** et enregistrez une clé
Google ou OpenAI dans Réglages → Clés. La voix en ligne marche dans une
WebView, sans pont.

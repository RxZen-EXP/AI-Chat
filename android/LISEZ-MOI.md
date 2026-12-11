# Entendre la voix dans l'APK

## Pourquoi il faut un pont

Une WebView Android **n'a pas** `speechSynthesis`. La page reste muette si
elle compte seulement sur la voix du navigateur. MDN et le rapport Chromium
40417848 le disent clairement.

Le pont donne le moteur TTS d'Android à la page :

- gratuit, immédiat, hors ligne ;
- la voix française installée sur le téléphone ;
- le même débit et la même hauteur que dans les réglages de Nova.

La page utilise le pont s'il existe. Sinon `speechSynthesis`. Sinon la voix
en ligne (clé API).

## 1. Copier le fichier Java

Copiez `AndroidTTS.java` dans
`app/src/main/java/<votre package>/AndroidTTS.java`.

Changez la première ligne :

```java
package com.nova.app;   // votre package
```

## 2. Brancher dans MainActivity

Avant `webView.loadUrl(...)` :

```java
WebSettings s = webView.getSettings();
s.setJavaScriptEnabled(true);
s.setMediaPlaybackRequiresUserGesture(false);

novaTts = new AndroidTTS(this, webView);
webView.addJavascriptInterface(novaTts, "AndroidTTS");
```

Dans `onDestroy()` :

```java
if (novaTts != null) novaTts.shutdown();
```

## 3. Le manifeste

```xml
<uses-permission android:name="android.permission.INTERNET"/>

<!-- Android 11 et plus : laisser l'application voir le moteur vocal -->
<queries>
  <intent>
    <action android:name="android.intent.action.TTS_SERVICE"/>
  </intent>
</queries>
```

## 4. Recompiler et vérifier

1. Installez l'APK.
2. Ouvrez Réglages → Voix.
3. Touchez « Actualiser les voix ». La liste doit montrer les voix du
   téléphone, françaises en tête.
4. Touchez « Tester la voix » : la phrase part tout de suite.
5. Touchez « Installer des voix » si la liste est vide : Android ouvre
   l'écran des voix, ou l'installation des données vocales françaises.

Vérification dans le journal :

```bash
adb logcat | grep -i "texttospeech\|AndroidTTS\|nova"
```

## La voix Samsung

La classe demande d'abord le moteur `com.samsung.android.tts`. C'est la voix
Samsung du téléphone, celle des réglages Android.

- Si le moteur Samsung est absent, le moteur par défaut prend le relais.
- Le débit est réglé par `setSpeechRate` (1.4 par défaut). Le moteur Samsung
  parle plus vite sans changer la hauteur : le timbre reste le même.
- La page met les voix Samsung en tête de la liste.

La page essaie aussi les noms `AndroidAPI` et `Android` : certains fabricants
d'APK exposent `speak(texte)`. Si votre fabricant ne compile pas de code natif
et n'a pas de fonction `speak`, la voix Samsung n'est pas accessible. Dans ce
cas, la page lit avec la voix en ligne (Google). Pour la voix Samsung, il faut
un APK qui contient cette classe.

## Le contrat entre la page et l'application

La page appelle :

| Appel | Rôle |
| --- | --- |
| `AndroidTTS.voices()` | liste JSON `[{name, lang, local, quality}]` |
| `AndroidTTS.speak(texte, débit, hauteur)` | lecture simple |
| `AndroidTTS.speak(texte, langue, débit, hauteur, id)` | lecture suivie |
| `AndroidTTS.stop()` | arrête la lecture en cours |
| `AndroidTTS.openSettings()` | écran des voix Android |

L'application répond :

| Appel | Rôle |
| --- | --- |
| `window.AndroidTTSBridge.onStart(id)` | la phrase commence |
| `window.AndroidTTSBridge.onEnd(id)` | la phrase est finie, la page enchaine |
| `window.AndroidTTSBridge.onError(id, code)` | échec, la page affiche un message |

La page accepte aussi le nom `NovaTTS` et le nom `AndroidTTS`.

## Sans pont

Mettez « Moteur vocal » sur **Voix en ligne (clé API)** et enregistrez une clé
Google ou OpenAI dans Réglages → Clés. La voix en ligne marche dans une
WebView.

## Les voix

Android fournit ses voix par le moteur TTS installé (Samsung, Google).
`AndroidTTS` fait trois choses :

- il liste les voix installées, sans les voix seulement réseau ;
- il choisit une voix française : `fr-FR` d'abord, hors ligne, puis la
  meilleure qualité (`très haute`, `haute`, `normale`) ;
- sans voix française, il prend la langue par défaut du téléphone et ne
  plante pas.

Si la liste reste vide, Android n'a pas de données vocales : le bouton
« Installer des voix » ouvre l'écran d'installation.

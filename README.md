# MinimalOS

Ambiente operativo Android (HOME / launcher predefinito) in **Java 17 puro**, senza
AndroidX, senza Jetpack Compose e senza alcuna libreria di terze parti.
Pensato per dispositivi ARM/ARM64 con hardware limitato: APK da **82 KB**, nessun
servizio in polling, nessun thread attivo a schermo fermo.

MinimalOS non cancella, non formatta e non modifica le app o i dati esistenti:
legge le applicazioni installate con `PackageManager` e le mostra con icone e nomi
reali. Le uniche azioni che toccano altre app sono quelle esplicite dell'utente
(apertura, `ACTION_DELETE`, `ACTION_APPLICATION_DETAILS_SETTINGS`), delegate al
framework Android.

## Download

Pagina con guida e privacy policy: **https://bertoccimatteo70-commits.github.io/MinimalOS/**

Due edizioni, stesso package e stessa firma: si installano l'una sopra l'altra.

| Edizione | File | Notifiche | Play Protect |
| --- | --- | --- | --- |
| Standard | [MinimalOS.apk](https://github.com/bertoccimatteo70-commits/MinimalOS/releases/latest/download/MinimalOS.apk) | no | nessun blocco automatico |
| Completa | [MinimalOS-full.apk](https://github.com/bertoccimatteo70-commits/MinimalOS/releases/latest/download/MinimalOS-full.apk) | si | puo' essere bloccata da browser: usare ADB o disattivare la scansione |

Requisiti: **Android 8.0 (API 26) o superiore**.

### Play Protect

Google blocca in automatico gli APK scaricati da browser, app di messaggistica o
file manager che dichiarano **notification listener**, SMS o accessibilita'. Per questo
l'edizione standard non contiene il `NotificationListenerService`: si installa senza
blocchi. L'edizione completa va installata con ADB (`adb install -r MinimalOS-full.apk`)
oppure disattivando temporaneamente *Play Store -> Play Protect -> Impostazioni ->
Analizza le app con Play Protect*, e riattivandolo subito dopo.

### Se il telefono dice "App non installata"

1. **Versione precedente con firma diversa**: disinstallala una volta. Le build prima
   della firma stabile usavano un'altra chiave (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`).
2. **Samsung (One UI 6+)**: disattiva *Blocco automatico* in Sicurezza e privacy:
   blocca qualsiasi APK fuori da Play Store e Galaxy Store.
3. **Xiaomi / Redmi / POCO**: consenti "Installa app sconosciute" per il file manager
   che usi.
4. **Da PC**, per vedere il codice di errore reale:
   `adb install -r MinimalOS.apk`
5. Non installare lo ZIP dell'artifact di Actions: non e' un APK.

## Build

Requisiti: JDK 17, Android SDK con `compileSdk 34`.

```bash
./gradlew assembleStandardRelease assembleFullRelease
```

APK firmati:

- `app/build/outputs/apk/standard/release/app-standard-release.apk`
- `app/build/outputs/apk/full/release/app-full-release.apk`

Il workflow `.github/workflows/build.yml` compila le due edizioni a ogni push, le
pubblica come artifact **MinimalOS-APK** nella scheda Actions e le allega alla
release `latest` con gli hash SHA-256 nelle note.

L'edizione `standard` non dichiara il `NotificationListenerService` (il manifest del
listener vive in `app/src/full/AndroidManifest.xml`), quindi non incorre nel blocco
automatico di Play Protect riservato alle app con accesso alle notifiche.

Parametri: `compileSdk 34`, `minSdk 26`, `targetSdk 34`, R8 + `shrinkResources`.

### Firma

La release è firmata con `keystore/minimalos-ci.jks` (alias `minimalos`, password
`minimalos-ci`). È una **chiave di test pubblica**: serve solo a garantire che tutte
le build abbiano la stessa firma e possano aggiornarsi l'una con l'altra. Non è
adatta a una pubblicazione sul Play Store: per quello crea una tua chiave privata e
sostituisci il file, oppure compila senza il keystore per usare la debug key locale.

## Primo avvio

1. Impostare MinimalOS come Home: toccare la voce **IMPOSTA COME HOME PREDEFINITA**
   in Home oppure Impostazioni → Sistema & Backup → OS predefinito.
2. Notifiche: Impostazioni → Notifiche & Filtri → Accesso notifiche e abilitare
   il servizio `MinimalOS - Accesso notifiche`.
3. File Manager: concedere l'accesso a tutti i file (Android 11+) o il permesso
   di archiviazione (Android 8-10) tramite il pulsante nella schermata.
4. Torcia: il permesso fotocamera viene chiesto al primo tocco del tasto TORCIA.

## Moduli

| Modulo | Note |
| --- | --- |
| Home | orologio 42sp, data, batteria, 5 tasti rapidi, dock 4 app, gesti |
| Drawer / Finder | griglia 4x5 · 4x6 · 5x6, filtro in memoria, menu contestuale |
| Notifiche | `NotificationListenerService` passivo, swipe per chiudere, silenziamento |
| File Manager | breadcrumb, copia/muovi/elimina/rinomina, cassaforte AES-256-GCM |
| System Monitor | `/proc/meminfo`, `/proc/stat`, cpufreq, thermal, batteria, processi |
| Terminale | `/system/bin/sh`, buffer 10.000 righe, TAB/CTRL+C/ESC/cronologia |
| Blocco | orologio, batteria, conteggio notifiche, torcia, BiometricPrompt/PIN |
| Impostazioni | 7 categorie, prima voce a metà schermo, backup cifrato |

## Sicurezza

- File: AES-256-GCM in streaming con chiave non esportabile nell'Android Keystore.
- PIN interno: PBKDF2-HMAC-SHA256 (120.000 iterazioni) sigillato con la chiave
  del Keystore; protegge Terminale, File Manager e Impostazioni.
- Backup: `/sdcard/os_backup.enc`, cifrato AES-256-GCM (il PIN non è incluso).
- Firma: chiave di test pubblica nel repo (vedi sopra), build sempre aggiornabili.

## Limiti noti

- Android espone a un'app solo una parte dei processi in esecuzione: il System
  Monitor mostra quelli visibili e apre Info app per l'arresto forzato.
- Il completamento TAB opera sui nomi file della radice, perché la shell non ha
  un pseudo-terminale disponibile senza root.
- La schermata di blocco si attiva al risveglio quando la Home è in primo piano
  (un launcher non può sostituire il keyguard di sistema).

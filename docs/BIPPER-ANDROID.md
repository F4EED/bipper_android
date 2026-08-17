# Application Android GerMaCrise

| | |
|:--|:--|
| **Dépôt** | [F4EED/bipper_android](https://github.com/F4EED/bipper_android) |
| **Base** | Fork [meshtastic/Meshtastic-Android](https://github.com/meshtastic/Meshtastic-Android) (KMP) |
| **Nom affiché** | **GerMaCrise** |
| **Portail** | [germacrise.wordpress.com](https://germacrise.wordpress.com/) |
| **Firmware cible** | Gaulix Bipper **v1.12.5+** (pagers L1/M1/M2 · PC crise XIAO S3+SX1262 · PC crise ThinkNode M2) |
| **Chemin local** | `C:\bipper_android` |
| **Écosystème** | Voir firmware [`docs/ECOSYSTEME-GAULIX.md`](https://github.com/F4EED/Bipper_L1Pro/blob/develop/docs/ECOSYSTEME-GAULIX.md) |

> **Règle** : cette app évolue **en même temps** que le firmware et le client web (protocole, tags, docs).

---

## Rôle

Application coordinateur / companion Meshtastic étendue pour le réseau **Gaulix** :

- **Gestion des alertes** (`#alerte`, `#secours`, `#vigilance`, `#info`, `#fin`) avec **nº**, **multi-entités**, historique et **ACK lecture** ;
- **Réception d’alerte** : style type FR-Alerte — sonnerie `meshtastic_alert` + vibreur, overlay / plein écran (texte jaune sur fond rouge), bouton **J'ai pris connaissance** ferme l’UI immédiatement → `#ack` local (bipper) ou `Pager ACK` broadcast Alerte + DM émetteur ;
- paramétrer un Bipper connecté (tags **T1–T10**, code, status, bips, `#ack`) ;
- **Signalement** : tous les boutons → **waypoint** (PortNum 8) sur **Fr_Balise** (0) puis **Alerte** (7), priorité **ALERT**, `wantAck=false`, GPS requis ;
- accès rapide à la gestion des alertes depuis **n’importe quel onglet**.

---

## Accès envoi d’alerte (partout)

| Entrée | Emplacement |
|:-------|:------------|
| **Icône alerte (gyrophare)** | Barre de navigation du bas, juste après **Messages** |
| **Icône alerte (gyrophare)** | Coin haut gauche (écrans racine sans bouton retour) |
| **Paramètres** | Section **Gestion des alertes** / **Paramétrer le Bipper** |
| Deep link | `…/bipper-alerts` → `SettingsRoute.BipperAlertSend` |
| Deep link | `…/bipper-report` → `SettingsRoute.BipperAlertSend` (onglet Signalement) |

Implémentation shell : `MeshtasticNavigationSuite` + `LocalOpenBipperAlertSend`.

---

## Écrans Bipper

| Route | Écran | Module |
|:------|:------|:-------|
| `SettingsRoute.BipperAlertSend` | GerMaCrise (Signalement / Message / Alertes / ACK) | `feature/settings/.../bipper/BipperAlertSendScreen.kt` |
| `SettingsRoute.BipperConfig` | Paramétrer le Bipper | `.../BipperConfigScreen.kt` |

### GerMaCrise — onglets

1. **Signalement** (1er, défaut) — catégories **Routes / Status / SDIS / Météo / Secourisme / Crise / ADRASEC** (matrice Excel + lot Secourisme + Météo, aligné web).
2. **Message** — composeur `#alerte [N] …` (canal Alerte ou DM).
3. **Alertes** — historique émises / en cours / clôturées (DataStore).
4. **ACK lecture** — parse des `Pager ACK alerte [#N] JJ/MM HH:MM[ — text][ | lat lon]`.

### Réception d’alerte (téléphone)

À la réception d’un message `#alerte` / `#secours` / `#vigilance` / `#info` (pas `#fin`, pas l’écho local) :

1. Service premier plan `PagerAlertAlarmService` — alarme **anxiogène** : sonnerie FR-Alerte (`raw.meshtastic_alert` en boucle, MediaPlayer + canal notif) avec repli ToneGenerator, volume max, haut-parleur forcé, vibration, jusqu’à ACK. ACK ferme l’UI rouge immédiatement (plus de retour overlay).
2. UI rouge plein écran : **overlay Compose** si GerMaCrise est au premier plan ; sinon réveil type `AlarmClock` + `PagerAlertAlarmActivity` (meilleure percée OEM / Crosscall).
3. Bouton **J'ai pris connaissance** → coupe la sonnerie **immédiatement**, puis :
   - **Bipper connecté** : envoie `#ack` en local (même procédure que l’appui bouton firmware → `acknowledgeAlert` : broadcast Alerte + DM émetteur + coupe buzzer bip + GPS Fr_Balise) ;
   - **Sinon** : `Pager ACK alerte…` en broadcast canal **Alerte** + **DM direct** vers l’émetteur.
4. Ferme l’UI.

Le message reste aussi dans le chat / notification classique (comportement inchangé). Les `Pager ACK` / `Pager OK|ERR|Gaulix` / `#ack` restent filtrés du chat et visibles dans l’onglet ACK.

### Signalement — catégories (aligné web)

Matrice `Signalement GerMaCrise_v1.xlsx` (boutons multi-onglets) + lot Secourisme (Poste secours, PMA, DPS, Zone triage, ZAV, Victime(s), Blessé léger/grave, Demande renfort, Fin d’intervention) + lot **Météo** (Pluie, Pluie forte, Orage, Fort orage, Brouillard, Neige, Grêle, Vent fort, Canicule, Gel, Verglas).

Payload : `PortNum.WAYPOINT_APP` (= 8). Code : `BipperReportViewModel.kt` (double TX Fr_Balise puis Alerte, pause 500 ms).  
Onglet **Météo** : mêmes envois que les autres catégories (`BipperReportCategory.METEO`).

**MQTT** : le **PC crise** ne publie pas MQTT en usine ; uplink via **passerelle MQTT dédiée** (`module.mqtt.enabled` + uplink **Alerte** + portée LoRa). Checklist : firmware `docs/ECOSYSTEME-GAULIX.md` § Checklist diagnostic MQTT.

---

## Protocole (aligné web + firmware) — v1.12

Code partagé KMP : `core/domain/.../bipper/`

| Fichier | Rôle |
|:--------|:-----|
| `AlertCommands.kt` | `formatPagerAlertCommand` / `parsePagerAlertCommand` / `formatPagerAck` / `parsePagerAck` |
| `ServiceTags.kt` | Tags **T1–T10** |
| `PagerStatus.kt` | Parse réponses `#status` |

Format filaire :

```text
#alerte|#secours|#vigilance|#info [N] <texte> [#entité…]
#fin [N] [#entité]
Pager ACK alerte [#N] JJ/MM HH:MM[ — text][ | latN/S lonE/W]
#ack
```

| Commande locale (DM vers le nœud connecté) | Effet |
|:-------------------------------------------|:------|
| `#status` / `#b` / `#code` / `#tagset` / `#tagval` | Config bipper |
| `#ack` | Simule l’appui bouton (`acknowledgeAlert`) — firmware **≥ v1.12.5** |

Exemples :

```text
#alerte 42 incendie hall #SDIS42 #test
#fin 42
Pager ACK alerte #42 31/07 10:35 — incendie hall | 45.12345N 4.56789E
#tagset T1=SDIS42,T2=test,T10=UDIOM42
#ack
```

Miroir TypeScript côté web : `apps/web/src/lib/bipper/alertCommands.ts`.  
Détail canonique : firmware `docs/ECOSYSTEME-GAULIX.md`.

> **État code Android** : aligné protocole **v1.12.5** (nº d’alerte, multi-entités, T1–T10, ACK `#N` + GPS, `#ack` local, alarme Morse SOS, signalement waypoint).

## Matériels firmware (connexion USB / BLE / Wi‑Fi)

### Pagers (`GAULIX_PAGER=1`) — paramétrage tags + alertes

| Matériel | Env PlatformIO | Usage côté app |
|:---------|:---------------|:---------------|
| Seeed Wio Tracker L1 Pro | `seeed_wio_tracker_L1` | Paramétrer le Bipper + GerMaCrise (alertes / signalement) |
| Seeed Wio Tracker L1 E-Ink | `seeed_wio_tracker_L1_eink` | Idem |
| Elecrow ThinkNode M1 | `thinknode_m1` | Idem |
| Elecrow ThinkNode M2 | `thinknode_m2` | Idem (bipper OLED) |

Détection HW pager : `SEEED_WIO_TRACKER_L1` / `_EINK` / `THINKNODE_M1` / `THINKNODE_M2` (`isBipperHardwareModelName`).

### Nœuds PC de crise (`GAULIX_PC_NODE=1`) — radio coordinateur

| Matériel | Env PlatformIO | Connexion | Notes |
|:---------|:---------------|:----------|:------|
| Seeed XIAO ESP32-S3 + Wio-SX1262 | `seeed-xiao-s3-gaulix` | USB / BLE / Wi‑Fi | Sans écran — GerMaCrise (alertes / signalement) ; pas de tags pager locaux |
| Elecrow ThinkNode M2 | `thinknode_m2-gaulix` | USB / BLE / Wi‑Fi | **OLED** statut Meshtastic ; pas d’UI pager — distinct de `thinknode_m2` (bipper) |

Usine PC crise (`GAULIX_PC_NODE`) : nom long **Gaulix PC Crise**, nom court **🔴**, rôle **CLIENT**, rebroadcast **LOCAL_ONLY**, EU868 / canaux Gaulix.  
Flash M2 PC crise : `pio run -e thinknode_m2-gaulix -t upload --upload-port COMx` (CH340).

> **PC crise via le client web** (pas cette app) : USB = Web Serial → **Chromium / Chrome / Edge** recommandés. Firefox < 151 et Safari ne gèrent pas l’USB navigateur. Sous **Linux**, Chromium et Chrome masquent Web Bluetooth tant que `chrome://flags/#enable-experimental-web-platform-features` n’est pas *Enabled*. Le lanceur web ouvre un **profil dédié** (les flags d’un Chromium déjà ouvert sont ignorés). Snap : `sudo snap connect chromium:bluez`. Voir web `docs/BIPPER-WEB.md`.
>
> Correctif Web Bluetooth Linux / Chromium :
>
> - fichiers déjà dans ce dépôt : `integrations/client_web_MT_bipper/`
> - appliquer sur un clone du client web :
>
> ```bash
> bash integrations/client_web_MT_bipper/apply-to-web-client.sh /chemin/vers/client_web_MT_bipper
> ```
>
> - ou `git am docs/patches/0001-fix-web-bluetooth-linux.patch`
>
> **Messages multi-canaux** : si le client web affiche le même texte sur Fr_Balise / Fr_EMCOM / Fr_BlaBla alors que **cette app** (même nœud en USB/BT) est correcte → bug historique web (OPFS), pas firmware ni APK. Pas de rebuild Android pour ce correctif.

**Horloge radio** : à `onNodeDbReady`, l’app envoie `AdminMessage.set_time_only` (heure téléphone) puis un retry à +2 s. Firmware Gaulix force l’appli RTC (`forceUpdate`) pour que les ACK pager `JJ/MM HH:MM` soient corrects.

---

## Identifiant application

`APPLICATION_ID=org.germacrise.app` (pas `com.geeksville.mesh`) — évite le conflit de signature avec Meshtastic Play Store / F-Droid.

- Release : `org.germacrise.app`
- Debug fdroid : `org.germacrise.app.fdroid.debug`

## Build APK (fdroid)

Prérequis : **JDK 25**, Android SDK, `local.properties` (voir `AGENTS.md` / `.skills/project-overview`).

`minSdk = 26` (Android 8+) — testé sur **Crosscall Core-X4** (Android 10 / API 29, Snapdragon 450, arm64-v8a).

### Debug

```bat
set JAVA_HOME=C:\Program Files\Microsoft\jdk-25.0.3.9-hotspot\
set ANDROID_HOME=C:\Android\Sdk
set VERSION_CODE=99999
set VERSION_NAME=2.7.0-local
gradlew.bat :androidApp:assembleFdroidDebug --no-daemon --no-configuration-cache
```

```text
androidApp/build/outputs/apk/fdroid/debug/androidApp-fdroid-universal-debug.apk
```

### Release (signée GerMaCrise)

Nécessite `keystore.properties` (non versionné). Variantes ABI + universal :

```bat
gradlew.bat :androidApp:assembleFdroidRelease --no-daemon --no-configuration-cache
```

```text
androidApp/build/outputs/apk/fdroid/release/androidApp-fdroid-universal-release.apk
androidApp/build/outputs/apk/fdroid/release/androidApp-fdroid-arm64-v8a-release.apk
androidApp/build/outputs/apk/fdroid/release/androidApp-fdroid-armeabi-v7a-release.apk
```

Espace disque recommandé : **≥ 15 Go** libres pour un build propre.

---

## Installation sur téléphone

GerMaCrise (`org.germacrise.app`) peut coexister avec Meshtastic officiel (`com.geeksville.mesh`).

### Via ADB (recommandé)

1. Paramètres → À propos → taper 7× sur **Numéro de build** (parfois sous **Infos logicielles**)
2. Système → Options pour les développeurs → **Débogage USB**
3. Brancher en **MTP / transfert de fichiers** (pas charge seule / stockage de masse seul)
4. Accepter « Autoriser le débogage USB ? » sur le téléphone

```bat
set ANDROID_HOME=C:\Android\Sdk
adb install -r -t androidApp\build\outputs\apk\fdroid\release\androidApp-fdroid-universal-release.apk
```

### Via fichier APK (sans PC)

1. Copier l’APK **universal** dans **Téléchargements** (mémoire **interne**, pas carte SD)
2. Paramètres → Accès spécial → **Installer des applis inconnues** → autoriser **Fichiers**
3. Ouvrir l’APK depuis Téléchargements
4. Si une ancienne GerMaCrise est présente avec une autre signature : la **désinstaller** d’abord

### Releases GitHub

APK signés : [github.com/F4EED/bipper_android/releases](https://github.com/F4EED/bipper_android/releases) (tags `germacrise-v*`).

```bat
adb install -r -t GerMaCrise-fdroid-universal-release.apk
```

---

## Client desktop Linux (AppImage)

Le module `desktopApp` est empaqueté **GerMaCrise** (`org.germacrise.desktop`).

### Build AppImage (Docker)

```powershell
# Docker Desktop requis (engine Linux)
.\scripts\build-germacrise-appimage.ps1
```

Sortie : `GerMaCrise.AppImage` à la racine du dépôt.

```bash
chmod +x GerMaCrise.AppImage
./GerMaCrise.AppImage
```

> L’AppImage ne se génère pas nativement sous Windows — utiliser le conteneur `scripts/Dockerfile.appimage`.

### « Application non installée » sans détail

Sur certains Crosscall (ex. Core-X4 Android 10), l’install via le gestionnaire de fichiers / SD échoue avec ce message générique alors que l’APK est valide. Contournement : **`adb install`** (ci-dessus). Vérifier aussi : espace libre `/data`, APK non corrompu, sources inconnues autorisées pour l’appli qui ouvre le fichier.

---

## Rebranding GerMaCrise

| Élément | Valeur |
|:--------|:-------|
| Nom app | **GerMaCrise** (`meshtastic_app_name` / `app_name`) |
| Portail | [germacrise.wordpress.com](https://germacrise.wordpress.com/) |
| Icône lanceur | Adaptive `ic_launcher*` + mipmaps — mesh + antenne + alerte, fond orange `#E85D04`, motif `#0F172A` (pas de branding Gaulix lettre G) |
| Logo in-app / README | `core/resources/.../drawable/gaulix_rond.png` (même artwork que l’icône) |
| Play Store 512 | `androidApp/src/main/ic_launcher2-playstore.png` |
| Icône envoi alerte | `ic_bipper_alert_siren.xml` — miroir web : `shared-assets/bipper_alert_siren.svg` |
| Nom court radio PC crise | **🔴** (défaut firmware `GAULIX_PC_NODE` ; visible dans la liste des nœuds) |

---

## Sync écosystème

| Chemin | Rôle |
|:-------|:-----|
| `.cursor/rules/gaulix-ecosystem-sync.mdc` | Obligation d’évoluer avec firmware + web |
| `docs/BIPPER-ANDROID.md` | Ce document |
| Firmware `docs/ECOSYSTEME-GAULIX.md` | Vue d’ensemble 3 briques |

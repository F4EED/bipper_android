# Application Android Gaulix_bipper

| | |
|:--|:--|
| **Dépôt** | [F4EED/bipper_android](https://github.com/F4EED/bipper_android) |
| **Base** | Fork [meshtastic/Meshtastic-Android](https://github.com/meshtastic/Meshtastic-Android) (KMP) |
| **Nom affiché** | **Gaulix_bipper** |
| **Firmware cible** | Gaulix Bipper **v1.12+** (L1 Pro · ThinkNode M1/M2 · PC crise XIAO S3+SX1262) |
| **Chemin local** | `C:\bipper_android` |
| **Écosystème** | Voir firmware [`docs/ECOSYSTEME-GAULIX.md`](https://github.com/F4EED/Bipper_L1Pro/blob/develop/docs/ECOSYSTEME-GAULIX.md) |

> **Règle** : cette app évolue **en même temps** que le firmware et le client web (protocole, tags, docs).

---

## Rôle

Application coordinateur / companion Meshtastic étendue pour le réseau **Gaulix** :

- **Gestion des alertes** (`#alerte`, `#secours`, `#vigilance`, `#info`, `#fin`) avec **nº**, **multi-entités**, historique et **ACK lecture** ;
- paramétrer un Bipper connecté (tags **T1–T10**, code, status, bips) ;
- **Signalement** : waypoints POI (incendie, axes, accident…) vers **Fr_Balise** / Primary — visibles sur cartes web / Android / iOS ;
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
| `SettingsRoute.BipperAlertSend` | Gestion des alertes (Signalement / Message / Alertes / ACK) | `feature/settings/.../bipper/BipperAlertSendScreen.kt` |
| `SettingsRoute.BipperConfig` | Paramétrer le Bipper | `.../BipperConfigScreen.kt` |

### Gestion des alertes — onglets

1. **Signalement** (1er, défaut) — waypoints POI → canal **Fr_Balise** / Primary ; types avec emoji Unicode sur carte.
2. **Message** — composeur `#alerte [N] …` (canal Alerte ou DM).
3. **Alertes** — historique émises / en cours / clôturées (DataStore).
4. **ACK lecture** — parse des `Pager ACK alerte [#N] JJ/MM HH:MM[ — text][ | lat lon]`.

### Signalement — types & icônes (aligné web)

| Type | Emoji | Codepoint |
|:-----|:------|:----------|
| Incendie | 🔥 | `0x1F525` |
| Axe inondé | 🌊 | `0x1F30A` |
| Axe barrée | 🚫 | `0x1F6AB` |
| Objet sur axe | 📦 | `0x1F4E6` |
| Arbre sur axe | 🌳 | `0x1F333` |
| Accident | 🚨 | `0x1F6A8` |

Position : GPS radio (nœud) ou GPS app. Envoi `PortNum.WAYPOINT_APP` (`icon` + `name` type `🔥 Incendie`).

---

## Protocole (aligné web + firmware) — v1.12

Code partagé KMP : `core/domain/.../bipper/`

| Fichier | Rôle |
|:--------|:-----|
| `AlertCommands.kt` | `formatPagerAlertCommand` / `parsePagerAlertCommand` / `parsePagerAck` |
| `ServiceTags.kt` | Tags **T1–T10** |
| `PagerStatus.kt` | Parse réponses `#status` |

Format filaire :

```text
#alerte|#secours|#vigilance|#info [N] <texte> [#entité…]
#fin [N] [#entité]
Pager ACK alerte [#N] JJ/MM HH:MM[ — text][ | latN/S lonE/W]
```

Exemples :

```text
#alerte 42 incendie hall #SDIS42 #test
#fin 42
Pager ACK alerte #42 31/07 10:35 — incendie hall | 45.12345N 4.56789E
#tagset T1=SDIS42,T2=test,T10=UDIOM42
```

Miroir TypeScript côté web : `apps/web/src/lib/bipper/alertCommands.ts`.  
Détail canonique : firmware `docs/ECOSYSTEME-GAULIX.md`.

> **État code Android** : aligné protocole **v1.12** (nº d’alerte, multi-entités, T1–T10, ACK `#N` + GPS, signalement waypoint).

## Matériels firmware (connexion USB / BLE)

| Matériel | Env | Usage côté app |
|:---------|:----|:---------------|
| Seeed Wio Tracker L1 Pro | `seeed_wio_tracker_L1` | Paramétrer le Bipper + gestion alertes |
| Seeed Wio Tracker L1 E-Ink | `seeed_wio_tracker_L1_eink` | Idem |
| Elecrow ThinkNode M1 | `thinknode_m1` | Idem |
| Elecrow ThinkNode M2 | `thinknode_m2` | Idem |
| Seeed XIAO ESP32-S3 + Wio-SX1262 | `seeed-xiao-s3-gaulix` | Radio **PC crise** (coordinateur) — alertes + signalements |

Détection HW pager : `SEEED_WIO_TRACKER_L1` / `_EINK` / `THINKNODE_M1` / `THINKNODE_M2` (`isBipperHardwareModelName`).

---

## Build APK (debug fdroid)

Prérequis : **JDK 25**, Android SDK, `local.properties` (voir `AGENTS.md` / `.skills/project-overview`).

```bat
set JAVA_HOME=C:\Program Files\Microsoft\jdk-25.0.3.9-hotspot\
set ANDROID_HOME=C:\Android\Sdk
set VERSION_CODE=99999
set VERSION_NAME=2.7.0-local
gradlew.bat :androidApp:assembleFdroidDebug --no-daemon --no-configuration-cache
```

APK :

```text
androidApp/build/outputs/apk/fdroid/debug/androidApp-fdroid-universal-debug.apk
```

Espace disque recommandé : **≥ 15 Go** libres pour un build propre.

---

## Rebranding

| Élément | Valeur |
|:--------|:-------|
| Nom app | Gaulix_bipper (`meshtastic_app_name` / `app_name`) |
| Logo | `core/resources/.../gaulix_rond.png` (README / branding) |
| Icône envoi alerte | `ic_bipper_alert_siren.xml` — miroir web : `shared-assets/bipper_alert_siren.svg` → `client_web_MT_bipper/apps/web/public/images/` |

---

## Sync écosystème

| Chemin | Rôle |
|:-------|:-----|
| `.cursor/rules/gaulix-ecosystem-sync.mdc` | Obligation d’évoluer avec firmware + web |
| `docs/BIPPER-ANDROID.md` | Ce document |
| Firmware `docs/ECOSYSTEME-GAULIX.md` | Vue d’ensemble 3 briques |

# Synchronisation client web

Modifications à reporter dans [client_web_MT_bipper](https://github.com/F4EED/client_web_MT_bipper) :

```text
integrations/client_web_MT_bipper/apps/web/...
  → apps/web/...   (mêmes chemins relatifs)
integrations/client_web_MT_bipper/scripts/...
  → scripts/...
integrations/client_web_MT_bipper/docs/...
  → docs/...
integrations/client_web_MT_bipper/install.sh
integrations/client_web_MT_bipper/creer-icone.sh
```

Contenu actuel :

- icône `bipper_alert_siren.svg` + navigation **Alertes** ;
- **Web Bluetooth Linux / Chromium** (profil dédié, flags, `snap connect chromium:bluez`).

Appliquer sur un clone local du client web :

```bash
bash integrations/client_web_MT_bipper/apply-to-web-client.sh /chemin/vers/client_web_MT_bipper
```

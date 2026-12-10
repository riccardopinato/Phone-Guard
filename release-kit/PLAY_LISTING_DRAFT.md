# Phone Guard — bozza descrizioni Google Play (P2, NON APPROVATA)

**Sorgente considerata:** `riccardopinato/Phone-Guard@3cb3922ea6649e3a817525dfb44a1385b0ba5b43` (main, versione 0.9.7 / versionCode 9). Funzioni descritte dalla versione in `README.md`, `AGENTS.md`, `app/build.gradle.kts` e `AndroidManifest.xml`.

**Stato:** `SOURCE_ONLY_STORE_LISTING_DRAFT`. Non è una promessa di sicurezza, un prodotto certificato fisicamente, una Privacy Policy legale o una scheda Play Console approvata. Le modifiche in PR non integrate sono fuori ambito.

## Italiano

- Titolo: Phone Guard
- Descrizione breve: Allarmi locali per movimenti, ricarica e accessori del telefono.

### Descrizione completa (bozza)

Phone Guard offre sei modalità di protezione configurabili per il tuo smartphone Android: Table, Pocket, Bag, Charging, Accessory e Journey.

Puoi impostare un controllo del movimento su un tavolo, in tasca o in borsa, oppure attivare avvisi collegati alla rimozione dell'alimentazione o di un accessorio audio connesso. Journey offre una modalità a durata limitata. Le condizioni rilevate dipendono dai sensori e dalle autorizzazioni disponibili sul dispositivo.

La protezione usa un servizio Android in primo piano e una notifica visibile. Puoi regolare il comportamento degli avvisi, controllare le funzionalità supportate dal telefono e utilizzare PIN e, quando disponibile, biometria forte per autorizzare la disattivazione.

I dati di configurazione e gli eventi sono gestiti localmente nel codice attuale. Phone Guard non dichiara funzioni di tracciamento GPS, acquisizione del microfono o sincronizzazione cloud.

**Limiti:** l'app non impedisce il furto né garantisce un allarme in ogni condizione. Le restrizioni Android, la chiusura forzata, il risparmio energetico, i permessi negati e l'hardware possono limitare i rilevamenti e gli avvisi.

## English

- Title: Phone Guard
- Short description: Local alerts for motion, charging and phone accessory changes.

### Full description (draft)

Phone Guard offers six configurable Android phone protection modes: Table, Pocket, Bag, Charging, Accessory and Journey.

Choose a motion-based mode when leaving your phone on a surface, in a pocket or in a bag. Charging and Accessory modes can alert you when monitored power or connected audio accessories are removed. Journey provides time-bounded protection. Availability depends on your phone's sensors, active permissions and Android restrictions.

Phone Guard uses a visible Android foreground service while monitoring. You can configure alarm behavior, check supported capabilities and use a PIN or eligible strong biometrics for owner verification when disabling protection.

The current app is designed for local settings and event history, without GPS tracking, microphone recording or cloud account synchronization.

**Limits:** this app cannot guarantee theft prevention or alarm delivery in every situation. Android background restrictions, force-stop, battery policies, disabled permissions and hardware differences may affect performance.

## Gate P2 da verificare prima di pubblicare

- [ ] Controllo titolare su branding, canali di vendita, prezzo/free, pubblico/età e promesse consentite.
- [ ] Riscontro delle funzioni sulla release esatta con package `com.riccardopinato.phoneguard`; nessuna funzione di PR sperimentali importata nella descrizione.
- [ ] `targetSdk=37` e `compileSdk=37` sono nel Gradle sorgente, non provano l'AAB finale o il comportamento Android 16/17.
- [ ] Permessi sorgente: `FOREGROUND_SERVICE_SPECIAL_USE`, `ACTIVITY_RECOGNITION`, `POST_NOTIFICATIONS`, `CAMERA`, sensori e `USE_BIOMETRIC`. Verificare manifest merged, LED/flash, richieste contestuali, fallback e dichiarazioni Play.
- [ ] FGS specialUse: dimostrare necessità, trigger volontari, stato visibile, STOP, video esatto e test Doze/OEM su dispositivi reali.
- [ ] Verificare backup, conservazione eventi, cancellazione e uso effettivo di ogni SDK per Data Safety; nessuna affermazione assoluta sulla telemetria di dipendenze.
- [ ] Pubblicare una Privacy Policy HTTPS approvata con referente legale e contatto supporto, collegarla dall'app, verificare accesso reale.
- [ ] Screenshot e grafica del dispositivo reale, lingue/supporto, AAB e certificato tracciati, QA Pixel/Samsung/Xiaomi, eventuale Internal/Closed Test.
- [ ] Titolare conferma scheda, contenuti, test e invio Play Console.

**Gate invariati:** `store_listing=NOT_VERIFIED`, `privacy_public=NOT_VERIFIED`, `physical_qa=NOT_VERIFIED`, `fgs_declaration=NOT_VERIFIED`, `play_console=NOT_VERIFIED`. I test dei formati testo non equivalgono a conformità o approvazione.

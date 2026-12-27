# Phone Guard — fascicolo Android Google Play (preparazione)

Checklist PDF App Factory 09/12/2026, sez. 1–12. Snapshot 0586b41ef439b4ac20a834ac74c9c3d8186fa82a, non un artifact distribuito. 0 gate PASS, compilazione Play e dichiarazioni legali NON eseguite.

## Specificità
- [ ] FGS specialUse per protezione Table/Pocket/Bag/Charging/Accessory/Journey: test di necessità user-triggered, stop, UI e video senza simulazioni.
- [ ] Permesso ACTIVITY_RECOGNITION e provider Play Services: richieste contestuali, fallback quando negato, dichiarazioni di app activity e SDK transitivi.
- [ ] Sensori, feedback allarme e device audio: mai promettere assenza di falsi positivi o antintrusione garantita; proof su dispositivi Pixel/Samsung/Xiaomi.
- [ ] Per pubblicare come app a pagamento serve scelta prima della prima release; nessun Billing/Ad SDK nel sorgente controllato.

## Per ogni pubblicazione
- [ ] Account verificato, privacy legal entity, trader/merchant, fiscalità e prezzi approvati dal titolare.
- [ ] Identificatore Android definitivo, targetSdk/manifest merged/SDK, build firmata AAB, SHA, Play App Signing e aggiornamento conservativo.
- [ ] Inventario completo di dati, terze parti, storage, backup, account/cloud/ads/AI e ogni permesso Android sensibile.
- [ ] Privacy HTML HTTPS pubblicata e in-app, GDPR/diritti, Data Safety nel portale, ad/age content/IARC e cancellazione account se dovuta.
- [ ] Diritti materiali (immagini, marchi, SDK, font), listing onesto, grafica Store e screenshot fisici.
- [ ] Play Internal Testing e closed test se applicabile, QA fisica, evidence bound e rollout solo con OK owner.

Flag dichiarati dal sorgente, da verificare su AAB: {"accounts":false,"ads":false,"in_app_purchases":false,"cloud_sync":false,"foreground_service":true,"sensitive_permissions":true}. Nessun URL fittizio.

## P2 — descrizioni preliminari (10/12/2026)

La bozza IT/EN `release-kit/PLAY_LISTING_DRAFT.md` è costruita sul codice presente su `main` 0.9.7, non costituisce promozione o accettazione di store_listing. È soggetta alla verifica del titolare, a QA fisica e alle dichiarazioni Android FGS, sensori e dati sul pacchetto esatto. La scelta free/paid non è stata effettuata dall'agente. Tutti i gate applicabili restano `NOT_VERIFIED`.

## Delta source-only — permessi, SDK e backup (27/12/2026)

Riferimento esatto `main@46d3b339e116e223eb6236f961286143c0f9c17b`; non prova del candidato firmato o del traffico SDK.
- `app/src/main/AndroidManifest.xml` (`45e57794b0c8c43700f6535f18d0b7b42406680b`) dichiara ACTIVITY_RECOGNITION e variante Play Services fino ad API 28, CAMERA, USE_BIOMETRIC, notifiche, wake lock, boot, FGS specialUse e modifica audio. Dichiara inoltre il sottotipo FGS per protezione attivata dall'utente, standby opzionale condiviso per auto-arm in carica e Adaptive Auto Guard (finestre sensoriali dopo screen-off). Le dichiarazioni e il video devono mostrare i percorsi reali, disattivazione e condizioni di stop; non equivalgono a promessa di antintrusione garantita.
- `app/build.gradle.kts` (`e776dd6892e8050b6e364ef1ddb133e21bc5fefa`) include Play Services Location 21.4.0: il manifest sorgente non dichiara GPS/location; la dipendenza supporta il contesto attività opzionale descritto nella bozza tecnica. Verificare SDK transitivi, richieste effettive, rete e dinamiche di consenso, senza dedurre assenza di raccolta dal manifest.
- `app/src/main/res/xml/backup_rules.xml` (`c231d6c367ebbd9962debd2063d1ab5df3ed4fbd`) e `app/src/main/res/xml/data_extraction_rules.xml` (`039ca2f50af40fb63b2704ead0440b2cd58dcf26`) sono attivate nel manifest con allowBackup=true. Includono solo datastore/phone_guard_settings.preferences_pb; escludono datastore sicurezza, events.json, sessione runtime e lease volume. Il cloud backup ha disableIfNoEncryptionCapabilities=false: non affermare che le preferenze incluse siano sempre cifrate dal trasporto. Provare cloud backup e device transfer separatamente, verifica assenza di sicurezza/sessione/storico e non confondere con condivisione volontaria dei report.
- La bozza PRIVACY_POLICY_DRAFT_0_9_7.md resta tale; riconciliare il testo sul bundle effettivo, control-flow Android/OEM e SDK prima della Console. URL e gate del Release Kit non cambiano.

Nessun gate chiuso o dichiarazione legale approvata.

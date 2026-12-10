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

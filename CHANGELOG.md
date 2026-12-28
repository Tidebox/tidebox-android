# What is new in Tidebox for Android

Every version has a section `## <versionName>` with the notes in Italian
(`### it`) and in English (`### en`). `scripts/release.sh` publishes them with
the APK, and the app shows them when it offers the update.

## 1.7.1

### it
- Backup della fotocamera: "Tutti gli album" si sceglie e si toglie con un tocco, e vale anche per gli album che arriveranno. Sotto c'è l'elenco, con la foto più recente di ogni album e quante ne contiene. La scelta che avevi fatto resta.
- Se non è scelto nessun album il backup non carica niente, e lo dice. Prima, tolto l'ultimo album, li caricava tutti.
- Un album tolto mentre il backup è in corso si ferma subito, invece che al backup successivo.
- Aprire l'app, o scegliere gli album, mentre il backup partito da solo è in corso non lo interrompe più. Prima si fermava a metà e il resto aspettava fino a un'ora.
- L'avviso "Tidebox può vedere solo le foto che hai selezionato" si legge bene: un pulsante finiva schiacciato in una colonna di lettere.
- Durante il backup i numeri delle foto caricate e in attesa si aggiornano a ogni foto.
- Dare il permesso di leggere le foto solo per vedere gli album non accende più il backup.

### en
- Camera backup: "All albums" is one tap to choose and one to clear, and it covers albums added later too. Below it is the list, with the newest photo of each album and how many it has. The choice you had made stays.
- With no album chosen the backup uploads nothing, and says so. Before, taking off the last album uploaded them all.
- An album taken off while the backup is running stops at once, instead of at the next backup.
- Opening the app, or choosing the albums, while a backup that started by itself is running no longer stops it. Before, it stopped halfway and the rest waited up to an hour.
- The note "Tidebox may see only the photos you selected" can be read properly: one button was squeezed into a column of letters.
- During a backup the numbers of uploaded and waiting photos change with every photo.
- Giving access to the photos just to see the albums no longer turns the backup on.

## 1.7.0

### it
- Tidebox per Android è software libero: il codice è pubblico, con licenza AGPL 3.0. In Impostazioni > Informazioni trovi il codice e le licenze di tutto ciò che l'app contiene.
- L'app ha un nuovo identificativo, quindi per Android è un'app nuova. Se hai una versione fino alla 1.6: lascia finire i caricamenti, installa questa, abbina di nuovo il telefono e poi disinstalla la vecchia. Sul server non cambia niente e il backup riconosce le foto già caricate.
- Ci sono due versioni, uguali in tutto il resto: una si aggiorna dal tuo server, come prima; l'altra lascia gli aggiornamenti all'app con cui l'hai installata e non può installare niente. Puoi passare dall'una all'altra senza perdere i dati.
- Android 17: se il server è sulla stessa rete Wi-Fi del telefono, l'app chiede il permesso di raggiungerlo. Senza, Android blocca la connessione e il server sembrava spento.
- Mappa delle foto: il credito a OpenStreetMap si legge per intero, anche con il tema scuro.

### en
- Tidebox for Android is free software: the code is public, under the AGPL 3.0. Settings > About has the code and the licenses of everything the app contains.
- The app has a new id, so for Android it is a new app. If you have a version up to 1.6: let the uploads finish, install this one, pair the phone again, then uninstall the old one. Nothing changes on the server, and the backup recognises the photos it already has.
- There are two builds, the same in everything else: one updates itself from your server, as before; the other leaves updates to the app you installed it with and cannot install anything. You can move from one to the other without losing data.
- Android 17: if the server is on the same Wi-Fi as the phone, the app asks for the permission to reach it. Without it Android blocks the connection, and the server looked switched off.
- Map of the photos: the credit to OpenStreetMap can be read in full, with the dark theme too.

## 1.6.0

### it
- Nuova scheda "Condivisi con me": le cartelle e i file che altre persone dello stesso server condividono con te, con il nome di chi li ha condivisi e il permesso (solo lettura o modifica). Serve il server 0.4.0 o successivo.
- Nelle cartelle condivise in modifica puoi caricare, creare cartelle, rinominare, spostare ed eliminare; con il solo permesso di lettura puoi aprire, salvare sul telefono e copiare nei tuoi file. Quello che elimini va nel cestino di chi l'ha condiviso.
- La scheda dei link pubblici ora si chiama "Link".
- Se l'amministratore disattiva il tuo account, l'app lo dice chiaramente e riprova da sola: quando l'account torna attivo riparte senza dover riassociare il telefono.

### en
- New "Shared with me" tab: the folders and files other people on the same server share with you, with who shared them and the permission (view only or edit). Needs server 0.4.0 or later.
- In folders shared with edit permission you can upload, create folders, rename, move and delete; with view permission you can open, save to the phone and copy into your own files. What you delete goes to the trash of the person who shared it.
- The public links tab is now called "Links".
- If the admin disables your account, the app says so clearly and tries again by itself: once the account is active again it carries on without pairing the phone again.

## 1.5.3

### it
- Nessun avviso sulle foto nella vista File: foto e video stanno semplicemente in Foto.
- Il backup non si ferma più con un errore quando il server è occupato o la rete cade per un attimo: aspetta e riprende dalla stessa foto.
- Tema chiaro, scuro o come il telefono, da scegliere in Impostazioni: è lo stesso del sito e cambia da solo quando lo cambi sul sito o su un altro telefono (serve il server aggiornato).

### en
- No notice about photos in the Files view: photos and videos simply live in Photos.
- The backup no longer stops with an error when the server is busy or the network drops for a moment: it waits and goes on from the same photo.
- Light, dark or same-as-the-phone theme, chosen in Settings: it is the same as on the website and changes by itself when you change it on the website or on another phone (needs an updated server).

## 1.5.2

### it
- L'app usa sempre i colori di Tidebox, uguali al sito, invece di quelli dello sfondo del telefono.
- Titoli più compatti: il contenuto parte subito sotto la barra di stato.
- Le schermate vuote hanno un'illustrazione ferma, senza animazioni.
- Il conteggio dei file mostra "200+ elementi" e in Condivisi non compare più "0 attivi su 0".
- Foto e video non compaiono più tra i file: stanno in Foto. Una cartella con foto lo dice e le apre con "Apri in Foto" (serve il server aggiornato).
- Backup e caricamenti vanno avanti anche a telefono bloccato: in Impostazioni "Lavoro a schermo spento" (e nella schermata Backup) chiede ad Android l'uso della batteria senza restrizioni; se Android ferma comunque il backup, una notifica spiega come sbloccarlo.
- "Esegui backup ora" e i caricamenti avviati da te partono subito.
- Schermate Backup, Dettagli, Link del file, Cestino, Richieste di accesso e PDF rifatte nello stile del resto dell'app.
- Nomi lunghi tagliati subito prima dell'estensione, icona giusta per gli installer non Android, "Adesso" invece di "0 minuti fa".
- Lettore video: messaggio chiaro quando un video non si può riprodurre, con "Apri con".
- Le liste restano al loro punto quando torni da un file; ricerca, Recenti e Preferiti mostrano data e cartella.
- Foto: la barra non cambia altezza fra le viste e il chip scelto resta visibile; mappa, persone e album automatici più ordinati.

### en
- The app always uses the Tidebox colours, the same as the website, instead of the phone's wallpaper colours.
- Compact titles: the content starts right below the status bar.
- Empty screens have a still illustration, without animations.
- The file count reads "200+ items" and Shared no longer shows "0 active of 0".
- Photos and videos are no longer listed among the files: they are in Photos. A folder with pictures says so and opens them with "Open in Photos" (needs an updated server).
- Backups and uploads go on with the phone locked: "Work with the screen off" in Settings (and on the Backup screen) asks Android for unrestricted battery use; if Android still stops the backup, a notification explains how to allow it.
- "Back up now" and the uploads you start begin at once.
- Backup, Details, file links, Trash, Sign-in requests and PDF screens redone in the style of the rest of the app.
- Long names are cut right before the extension, the right icon for non-Android installers, "Just now" instead of "0 minutes ago".
- Video player: a clear message when a video cannot be played, with "Open with".
- Lists keep their place when you come back from a file; search, Recent and Starred show date and folder.
- Photos: the bar keeps its height across views and the chosen chip stays visible; tidier map, people and automatic albums.

## 1.5.1

### it
- Se l'indirizzo del server è protetto da un accesso (per esempio Cloudflare Access), durante l'abbinamento l'app lo dice chiaramente invece di mostrare un errore incomprensibile.

### en
- When the server address is behind a sign-in (for example Cloudflare Access), pairing now says so clearly instead of showing a cryptic error.

## 1.5.0

### it
- Persone: in Foto i volti riconosciuti dal server, raggruppati per persona. Puoi dare un nome, unire due persone, nasconderne una, scegliere la copertina e spostare i volti sbagliati.
- Pulizia raffiche: una raffica alla volta, lo scatto migliore già scelto e gli altri nel cestino con un tocco (si può annullare).
- Servono un server Tidebox aggiornato e, per le Persone, il riconoscimento dei volti attivo.

### en
- People: the faces the server recognised in Photos, grouped by person. Name them, merge two people, hide one, pick the cover and move wrong faces.
- Burst cleanup: one burst at a time, the best shot already picked and the others trashed with one tap (can be undone).
- Needs an up-to-date Tidebox server and, for People, face recognition switched on.

## 1.4.1

### it
- Nuova icona di Tidebox: la T a forma di onda con la luna, anche nelle notifiche.

### en
- New Tidebox icon: the wave-shaped T with the moon, also in notifications.

## 1.4.0

### it
- CloudSpace ora si chiama Tidebox: nuovo nome e nuova icona.

### en
- CloudSpace is now called Tidebox: new name and new icon.

## 1.3.2

### it
- Tornando indietro dalla prima schermata l'app va in secondo piano senza l'animazione di Android che rimpiccioliva tutta la finestra in una scheda.

### en
- Going back from the first screen sends the app to the background without Android's animation that shrank the whole window into a card.

## 1.3.1

### it
- Animazione standard (scorrimento) quando torni indietro: le schermate nuove entrano da destra e tornando indietro escono verso destra, anche seguendo il gesto Indietro del telefono; tra le schede in basso una dissolvenza rapida. Con "Rimuovi animazioni" del sistema nessuna animazione.
- Backup della fotocamera: prima salvava solo le foto scattate dopo l'attivazione, quindi con le foto già presenti sul telefono non caricava niente. Ora all'attivazione chiede "Anche le foto già presenti" (scelta predefinita) o "Solo foto nuove".
- Backup della fotocamera: la schermata mostra cosa ha visto l'ultimo backup (foto trovate, già sul server, caricate, non riuscite, saltate e perché), l'avanzamento mentre lavora e il pulsante "Esegui il backup ora", che non interrompe più un backup già in corso.
- Backup della fotocamera: avviso chiaro con il pulsante per consentire l'accesso a tutte le foto quando è permesso solo "Seleziona foto"; notifica con l'avanzamento anche durante la preparazione; le foto più recenti vengono caricate per prime.
- Sblocco dell'app con impronta o PIN di nuovo funzionante: il pulsante "Sblocca" non rispondeva al tocco e la richiesta poteva non comparire tornando nell'app.

### en
- Standard (sliding) animation when going back: new screens come in from the right and going back moves them out to the right, also following the phone's Back gesture; a quick fade between the bottom tabs. With the system "Remove animations" setting, no animation.
- Camera backup: it only saved photos taken after it was turned on, so with the photos already on the phone it uploaded nothing. Now turning it on asks "Existing photos too" (the default) or "New photos only".
- Camera backup: the screen shows what the last run saw (photos found, already on the server, uploaded, failed, skipped and why), the progress while it works and the "Back up now" button, which no longer stops a backup already running.
- Camera backup: a clear warning with a button to allow access to all photos when only "Select photos" is allowed; a progress notification while preparing too; the newest photos are uploaded first.
- Unlocking the app with fingerprint or PIN works again: the "Unlock" button did not respond to taps and the prompt could fail to appear when coming back to the app.

## 1.3.0

### it
- Nuovo aspetto: Material 3 Expressive con i colori dello sfondo del telefono (Android 12 e successivi), forme più morbide, titoli grandi che si comprimono scorrendo, tema chiaro e scuro.
- Barra di navigazione in basso al posto del menu laterale: File, Foto, Condivisi e Altro (Recenti, Preferiti, Offline, Cestino, Caricamenti, Richieste di accesso, Impostazioni, con lo spazio usato).
- Nuova sezione Foto: cronologia per mese e giorno ("Oggi", "Ieri", date e luogo), griglia fitta con pizzico per cambiare le colonne, barra di scorrimento veloce con il mese, mappa con le foto raggruppate (OpenStreetMap), luoghi, album automatici (ricordi, viaggi, eventi) e album.
- File più leggibili: cartelle in alto come riquadri compatti, file come schede con l'anteprima a tutta larghezza, nome che mantiene visibile l'estensione, etichette colorate per tipo, durata sui video.
- Selezione multipla con pressione lunga e trascinamento, con una barra di azioni fluttuante.
- Animazioni: la foto si apre dalla sua miniatura e ci ritorna, trascina in basso per chiuderla, trascina in alto per le informazioni (fotocamera, esposizione, luogo con mappa); indietro predittivo; elementi che entrano in sequenza; indicatori di caricamento animati e segnaposto scintillanti.
- Lettore video con comandi nuovi (salti di 10 secondi, barra di avanzamento), impostazioni raggruppate in schede, schermate vuote animate con l'azione giusta, vibrazioni leggere sulle azioni. Con "Rimuovi animazioni" del sistema le animazioni continue si fermano.

### en
- New look: Material 3 Expressive with the colours of your wallpaper (Android 12 and later), softer shapes, large titles that shrink as you scroll, light and dark theme.
- Bottom navigation bar instead of the side menu: Files, Photos, Shared and More (Recent, Starred, Offline, Trash, Uploads, Sign-in requests, Settings, with the space used).
- New Photos section: timeline by month and day ("Today", "Yesterday", dates and place), dense grid with pinch to change the columns, fast scroller showing the month, map with grouped photos (OpenStreetMap), places, automatic albums (memories, trips, events) and albums.
- Easier to read files: folders on top as compact tiles, files as cards with an edge-to-edge preview, names that keep the extension visible, coloured type badges, length on videos.
- Multiple selection with long press and drag, with a floating action bar.
- Animations: a photo opens from its thumbnail and goes back into it, drag down to close it, drag up for the details (camera, exposure, place with a map); predictive back; items that come in one after another; animated loading indicators and shimmering placeholders.
- Video player with new controls (10 second skips, seek bar), settings grouped in cards, animated empty screens with the right next step, light haptics on actions. With the system "Remove animations" setting, looping animations stop.

## 1.2.0

### it
- Le foto caricate dal telefono mantengono la posizione GPS (serve il permesso di accesso alla posizione dei contenuti multimediali).

### en
- Photos uploaded from the phone keep their GPS location (requires the permission to access the location of media).

## 1.1.0

### it
- Aggiornamenti automatici: l'app controlla sul server se c'è una versione nuova, la scarica (in automatico con il Wi-Fi) e la installa.
- Nuova sezione Aggiornamenti nelle Impostazioni: versione installata, "Controlla ora", download automatico con Wi-Fi e note di rilascio.

### en
- Automatic updates: the app checks the server for a new version, downloads it (automatically on Wi-Fi) and installs it.
- New Updates section in Settings: installed version, "Check now", automatic download on Wi-Fi and release notes.

## 1.0.0

### it
- Prima versione.

### en
- First release.

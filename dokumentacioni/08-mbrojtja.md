# Projekti 09 — Përgatitja për mbrojtje

Për demonstrimin hape të njëjtën mbledhje si sekretar dhe si anëtar. Shfaq materialin, konfirmo pjesëmarrjen dhe hap votimin. Pas ndryshimit të totalit te klienti vëzhgues, mbyll pikën dhe shfaq procesverbalin në arkiv. Në fund trego raportin e `WorkflowIT` dhe rreshtin `UNIQUE` në skemë.

### 1. Çfarë problemi zgjidh sistemi?

Organizon rrjedhën e një mbledhjeje fakulteti nga thirrja deri te arkivi. Sekretari përgatit mbledhjen, anëtarët marrin materialet dhe votojnë, ndërsa sistemi ruan procesverbalin dhe vendimet për kërkim të mëvonshëm.

### 2. Si ndahet aplikacioni në tri shtresa?

JavaFX paraqet ndërfaqen. Serveri TCP zbaton autentikimin, autorizimin dhe rregullat e mbledhjeve. MySQL ruan të dhënat dhe zbaton kufizimet e integritetit. Moduli `protokolli` ndan kontratën e mesazheve mes klientit dhe serverit.

### 3. Çfarë bëjnë `ServerSocket` dhe `Socket`?

`ServerSocket` dëgjon në një adresë dhe pranon lidhje. Çdo lidhje ka një `Socket` dykahësh për lexim dhe shkrim. `TcpServer` dhe `SocketClient` përdorin implementimet TLS të këtyre klasave.

### 4. Si ndahet një mesazh nga tjetri në stream-in TCP?

`MessageCodec` shkruan fillimisht gjatësinë si një numër 32-bitësh dhe pastaj bajtet e objektit. Marrësi verifikon kufirin 5 MiB dhe lexon pikërisht aq bajte me `readFully`. Kjo funksionon edhe kur TCP i dorëzon bajtet në disa pjesë.

### 5. Si e dallon klienti përgjigjen nga njoftimi?

`Response` mban `requestId`, të cilin klienti e përdor për ta plotësuar kërkesën përkatëse në hartën e pritjes. `VoteEvent` është mesazh i nisur nga serveri për pamjen e votimit. Ai mund të arrijë në të njëjtin socket mes dy përgjigjeve.

### 6. Si lidhet kapitulli 40 me këtë projekt?

Kapitulli 40 paraqet aplikacionet me tri shtresa dhe callback-et që ia përcjellin klientit një ndryshim nga serveri. Projekti zbaton të njëjtën sjellje të njoftimit me objektin `VoteEvent` mbi protokollin TCP të projektit.

### 7. Pse përdoret `ExecutorService` në server?

`TcpServer` ia cakton çdo seancë një worker-i të pool-it. Lidhjet ekzekutohen paralelisht deri në kufirin e konfiguruar. Kur kapaciteti mbushet, lidhja e re mbyllet dhe klienti mund të provojë përsëri.

### 8. Pse çdo seancë ka një shkrues të vetëm?

Përgjigjet dhe njoftimet vendosen në një radhë dhe shkruhen me rend nga i njëjti thread. Nëse dy thread-e do të shkruanin në të njëjtin stream, gjatësia e njërës kornizë mund të përzihej me bajtet e tjetrës.

### 9. Çfarë ndodh kur një klient lexon ngadalë?

Radha ka kufi në numër mesazhesh dhe në bajte. Kur mbushet, serveri i mbyll socket-in asaj seance, prandaj një klient i ngadaltë nuk bllokon publikimin për të tjerët. Pas rilidhjes, klienti lexon gjendjen nga MySQL nëpërmjet serverit.

### 10. Si publikohen rezultatet pas votës?

Pas commit-it, `RequestDispatcher` shënon pikën te `VoteEventHub`. Publikuesi lexon gjendjen dhe totalet e konfirmuara dhe i vendos në radhët e seancave të autorizuara. Ndryshimet e afërta mund të përfshihen në të njëjtin njoftim.

### 11. Çfarë race condition shmang heqja e pikës nga grupi para leximit?

Një transaksion që konfirmohet gjatë leximit mund ta shënojë sërish pikën për ciklin tjetër. Nëse publikuesi do ta hiqte pikën pas leximit, mund të fshinte pikërisht shenjimin e asaj vote të re.

### 12. Pse përditësohet pamja me `Platform.runLater`?

Lexuesi i socket-it punon në sfond. Ai ia dërgon përditësimin JavaFX Application Thread. Kështu veprimet e rrjetit s’bllokojnë pamjen dhe kontrollet JavaFX ndryshohen nga thread-i i duhur.

### 13. Si pengohet kthimi i ekranit te një rezultat më i vjetër?

Gjendja e një pike ecën nga `PENDING` në `OPEN` dhe më pas në `CLOSED`. Për të njëjtën gjendje, numri i votave vetëm rritet. `VoteSnapshot.latest` kombinon përgjigjet dhe njoftimet duke mbajtur gjendjen më të avancuar dhe totalin më të ri.

### 14. Si sigurohet votimi i vetëm një herë?

Indeksi unik `UNIQUE (agenda_item_id, member_id)` bën që MySQL të konfirmojë vetëm një rresht për çiftin. `VotingService` e kthen shkeljen e çelësit unik në mesazhin për votë të regjistruar. Dy lidhje të së njëjtës llogari kanë të njëjtin `member_id`.

### 15. Pse nuk mjafton një SELECT para INSERT-it?

Dy seanca mund të kryejnë SELECT-in para se njëra të ketë bërë INSERT, prandaj të dyja mund të shohin që vota mungon. Kufizimi unik i InnoDB e zgjidh konfliktin gjatë futjes së rreshtit.

### 16. Si bëjnë progres votat paralele?

Secila kërkesë përdor një transaksion JDBC të vetin në `READ COMMITTED`. Leximet me `FOR SHARE` mbi pikën janë të pajtueshme me njëra-tjetrën. Anëtarët e ndryshëm futin rreshta me çelësa unikë të ndryshëm, edhe kur votojnë për të njëjtën pikë.

### 17. Çfarë ndodh kur mbyllja garon me një votë?

Nëse vota e merr e para lock-un e përbashkët, mbyllja pret përfundimin e transaksionit të saj. Nëse mbyllja e merr e para lock-un ekskluziv dhe konfirmohet, vota lexon `CLOSED` dhe refuzohet. Trigger-i SQL zbaton kontrollin e gjendjes edhe për `INSERT` të drejtpërdrejtë.

### 18. Pse ka rëndësi rendi i marrjes së lock-eve?

Operacionet e votimit i marrin lock-et sipas rendit llogari, mbledhje, pikë dhe ftesë. Rendi zvogëlon ciklet e pritjes. Nëse MySQL kthen mbrapsht një transaksion për deadlock, `JdbcStore` e riprovon të plotë deri në një kufi prej tri tentativash.

### 19. Si ruhen në mënyrë atomike vota dhe auditimi?

`VotingService` fut votën dhe auditimin duke përdorur të njëjtën lidhje JDBC. `JdbcStore` i konfirmon së bashku. Nëse një deklaratë dështon, rollback-u i heq ndryshimet e të gjithë veprimit dhe publikimi nuk niset.

### 20. Si kontrollohet autorizimi i një anëtari?

Identiteti merret nga seanca TLS pas hyrjes. `AuthService.requireUser` lexon llogarinë, rolin, aktivizimin dhe hash-in aktual. Shërbimi kontrollon më pas ftesën dhe mbledhjen e pikës. Kur roli ose fjalëkalimi ndryshon, seanca e vjetër kërkon identifikim të ri.

### 21. Si ruhen fjalëkalimet dhe si parandalohen injektimet SQL?

`PasswordHasher` përdor PBKDF2 me HMAC-SHA-256, 600 000 iteracione dhe salt të rastësishëm 16-bajtësh. Hash-et krahasohen me `MessageDigest.isEqual`. `JdbcStore` i lidh parametrat me `PreparedStatement`. Fjalëkalimi i MySQL dhe konfigurimi i TLS merren nga mjedisi i ekzekutimit.

### 22. Si kontrollohet një objekt i ardhur nga rrjeti?

`ObjectInputFilter` pranon klasat e protokollit dhe kufizon thellësinë, referencat dhe vargjet. Pas deserializimit, serveri kontrollon llojin e të dhënave për operacionin, identifikuesit, tekstet, madhësitë dhe lejet. Një kornizë e pavlefshme mbyll lidhjen.

### 23. Çfarë ndodh nëse klienti humb lidhjen menjëherë pasi shtyp Voto?

Vota mund të jetë konfirmuar ndërsa përgjigjja ka mbetur pa mbërritur. Klienti kërkon identifikim të ri dhe hap mbledhjen përsëri. Pamja lexon zgjedhjen e ruajtur për përdoruesin, ndërsa kufizimi unik pengon një votë të dytë.

### 24. Si prodhohet dhe kërkohet një vendim?

Sekretari gjeneron procesverbalin pasi mbyllen të gjitha pikat. Serveri merr lock ekskluziv mbi mbledhjen, llogarit totalet dhe ruan vendimet me procesverbalin në një transaksion. Pika miratohet kur votat **Për** i kalojnë votat **Kundër**. Pas arkivimit, kërkimi përdor titullin, tekstin e vendimit, intervalin e datave dhe ftesën e anëtarit.

### 25. Si provohet që 10 anëtarë votuan saktë njëkohësisht?

`WorkflowIT` hap serverin real TLS dhe 19 lidhje votuese. Një barrierë i nis së bashku dhjetë anëtarët dhe nëntë tentativa shtesë me të njëjtën llogari. Testi kontrollon dhjetë pranime, nëntë dublikatë, totalet 4 Për, 3 Kundër dhe 3 Abstenim në MySQL e te klienti vëzhgues, si edhe refuzimin pas mbylljes.

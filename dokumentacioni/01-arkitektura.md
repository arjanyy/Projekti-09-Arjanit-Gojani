# Projekti 09 — Arkitektura

Sistemi Elektronik për Mbledhjet dhe Vendimet e Fakultetit është një aplikacion JavaFX me server Java 25 dhe bazë të dhënash MySQL 8 me InnoDB. Klienti dërgon kërkesa nëpërmjet TCP, ndërsa serveri autentikon përdoruesin, zbaton rregullat e punës dhe njofton klientët kur ndryshojnë gjendja ose rezultatet e votimit.

## 1. Përbërësit

```mermaid
flowchart LR
    U["Administrator / Sekretar / Anëtar"]
    subgraph K["Klienti JavaFX"]
        UI["Pamjet sipas rolit"]
        C["Klienti TCP dhe marrja e njoftimeve"]
        UI <-->|"Veprime dhe përditësime"| C
    end
    P["Protokolli i përbashkët<br/>Kërkesa, përgjigje dhe njoftime Serializable"]
    subgraph S["Serveri Java"]
        L["ServerSocket<br/>Pranimi i lidhjeve"]
        E["ExecutorService<br/>Përpunimi i seancave"]
        R["Autentikimi dhe autorizimi"]
        A["Shërbimet e mbledhjeve,<br/>përdoruesve dhe votimit"]
        H["Publikimi i gjendjes së votimit"]
        L --> E --> R --> A
        A -->|"Pas commit-it"| H
        H -->|"Radhët e daljes"| E
    end
    DB[("MySQL / InnoDB<br/>Të dhënat dhe auditimi")]
    U --> UI
    C <-->|"TCP me TLS"| L
    C -.-> P
    E -.-> P
    A <-->|"JDBC / PreparedStatement"| DB
    H -->|"Lexon rezultatet"| DB
```

Maven ndërton tri module. `protokolli` përmban kontratën e rrjetit, kodimin dhe klientin TCP të përdorur nga JavaFX dhe testet integruese. `serveri` përdor protokollin dhe JDBC. `klienti` përdor protokollin dhe JavaFX. Hyrja në MySQL bëhet nga serveri. Klienti dhe serveri mund të ekzekutohen në kompjuterë të ndryshëm.

## 2. Rrjedha e punës dhe autorizimi

| Hapi | Sjellja |
| --- | --- |
| Thirrja | Sekretari cakton titullin, datën, orën dhe vendin, zgjedh anëtarët dhe publikon mbledhjen. Anëtarët e ftuar e gjejnë thirrjen në aplikacion. |
| Rendi i ditës | Sekretari shton, rendit dhe përditëson pikat. Pas publikimit, anëtarët e ftuar e shohin rendin e ditës. |
| Materialet | Sekretari ngarkon skedarë për një pikë. Anëtarët e ftuar mund t’i shkarkojnë nëpërmjet serverit. Madhësia maksimale e një skedari është 4 MiB. |
| Pjesëmarrja dhe votimi | Anëtari i ftuar konfirmon pjesëmarrjen. Për çdo pikë të hapur mund të votojë një herë me **Për**, **Kundër** ose **Abstenim**. Sekretari hap dhe mbyll secilën pikë. |
| Procesverbali dhe vendimet | Pasi mbyllen të gjitha pikat, sekretari gjeneron procesverbalin me të dhënat e mbledhjes, pjesëmarrjen dhe rezultatin e secilës pikë. Në të njëjtin transaksion ruhen vendimet e pikave. |
| Arkivi | Sekretari arkivon mbledhjen e finalizuar. Kërkimi mbulon titujt e mbledhjeve, vendimet dhe intervalet e datave. Anëtarët kërkojnë në arkivin e mbledhjeve ku kanë qenë të ftuar. |

Gjendjet e mbledhjes janë `DRAFT → SCHEDULED → IN_PROGRESS → FINALIZED → ARCHIVED`. Sekretari publikon draftin, ndërsa hapja e pikës së parë shënon fillimin e mbledhjes. Ftesat, rendi i ditës dhe materialet mund të ndryshohen para fillimit. Konfirmimi i pjesëmarrjes lejohet nga publikimi deri në finalizim. Një pikë kalon një herë nga `PENDING` në `OPEN` dhe pastaj në `CLOSED`. Pas finalizimit mbeten të disponueshme leximi dhe arkivimi.

| Roli | Lejet në server |
| --- | --- |
| Administrator | Krijon llogari, ndryshon rolet dhe statusin e tyre dhe rivendos fjalëkalimet. |
| Sekretar | Menaxhon mbledhjet, ftesat, pikat dhe materialet. Hap dhe mbyll votimin, gjeneron procesverbalet dhe vendimet dhe arkivon mbledhjet. |
| Anëtar | Sheh thirrjet, materialet, rezultatet dhe arkivin e mbledhjeve ku është i ftuar. Konfirmon pjesëmarrjen dhe voton për pikat e hapura të atyre mbledhjeve. |

Meqë specifikimi ia lë projektit rregullin e vendimmarrjes, pika miratohet kur votat **Për** janë më shumë se votat **Kundër**. Barazimi çon në mosmiratim. Abstenimet paraqiten veçmas. Ftesa dhe roli aktiv `MEMBER` përcaktojnë të drejtën e votës. Konfirmimi i pjesëmarrjes regjistrohet si fakt më vete në procesverbal.

## 3. Klasat kryesore

```mermaid
classDiagram
    direction LR
    class FacultyApp {
        +start(stage)
    }
    class SocketClient {
        +connect(host, port, tls, events, disconnected)
        +send(operation, payload) CompletableFuture
        +close()
    }
    class TcpServer {
        +await()
        +close()
    }
    class ClientSession {
        +run()
        +enqueue(frame)
        +close()
    }
    class MessageCodec {
        +read(input, expected) Message
        +encode(message) byte[]
        +write(output, frame)
    }
    class Message {
        <<interface>>
    }
    class Request {
        +long requestId
        +Operation operation
        +Payload payload
    }
    class Response {
        +long requestId
        +Code code
        +String text
        +Payload payload
    }
    class VoteEvent {
        +VoteSnapshot snapshot
    }
    class VoteSnapshot {
        +long meetingId
        +long itemId
        +VotingStatus status
        +int votesFor
        +int votesAgainst
        +int abstentions
    }
    class RequestDispatcher {
        +dispatch(session, request) Response
    }
    class AuthService {
        +login(credentials) Login
        +requireUser(connection, identity) User
    }
    class UserService {
        +listUsers(connection, actor, page)
        +saveUser(connection, actor, edit)
    }
    class MeetingService {
        +publish(connection, actor, meetingId)
        +confirmAttendance(connection, actor, meetingId)
        +generateMinutes(connection, actor, meetingId)
        +searchArchive(connection, actor, query)
    }
    class MaterialService {
        +upload(connection, actor, upload)
        +download(connection, actor, materialId)
    }
    class VotingService {
        +open(connection, actor, itemId)
        +register(connection, actor, cast)
        +close(connection, actor, itemId)
        +readSnapshot(connection, itemId) VoteSnapshot
    }
    class VoteEventHub {
        +markChanged(agendaItemId)
        -publishChanges()
    }
    class JdbcStore {
        +openConnection() Connection
        +transaction(work)
    }
    FacultyApp --> SocketClient
    SocketClient --> MessageCodec
    TcpServer "1" o-- "*" ClientSession
    ClientSession --> MessageCodec
    ClientSession --> RequestDispatcher
    MessageCodec ..> Message
    Message <|.. Request
    Message <|.. Response
    Message <|.. VoteEvent
    VoteEvent *-- VoteSnapshot
    RequestDispatcher --> AuthService
    RequestDispatcher --> UserService
    RequestDispatcher --> MeetingService
    RequestDispatcher --> MaterialService
    RequestDispatcher --> VotingService
    RequestDispatcher --> JdbcStore
    RequestDispatcher --> VoteEventHub
    AuthService --> JdbcStore
    UserService --> JdbcStore
    MeetingService --> JdbcStore
    MaterialService --> JdbcStore
    VotingService --> JdbcStore
    VoteEventHub ..> ClientSession
    VoteEventHub ..> JdbcStore
```

`Request` çifton një veprim me të dhëna të tipizuara, ndërsa `Response` kthen identifikuesin e kërkesës, kodin e rezultatit dhe të dhënat përkatëse. `VoteEvent` është mesazh i pavarur që sjell gjendjen dhe totalet e votimit. Seanca e autentikuar ruan identitetin e përdoruesit në server. Veprimet e klientit kalojnë nga `RequestDispatcher` dhe shërbimi përkatës.

## 4. Protokolli dhe lidhja

- Serveri pranon lidhje me `ServerSocket` dhe klienti lidhet me `Socket`. Implementimet TLS të këtyre klasave mbrojnë fjalëkalimet dhe materialet gjatë transmetimit. Klienti verifikon certifikatën dhe emrin e serverit. Klienti lexon automatikisht certifikatën publike nga `konfigurimi-lokal/serveri.crt`. Çelësi privat mbetet te serveri.
- Çdo mesazh ka një prefiks 32-bitësh me gjatësinë dhe përmban një objekt Java të serializuar. Marrësi kontrollon gjatësinë, me kufi 5 MiB, para alokimit. `ObjectInputFilter` lejon tipat e protokollit dhe kufizon thellësinë, referencat dhe madhësinë e vargjeve. Kornizat e pavlefshme mbyllin lidhjen, ndërsa kërkesat e lexueshme me të dhëna të pavlefshme marrin përgjigje me kod gabimi dhe tekst shqip.
- Serveri ia kalon çdo lidhje të pranuar një pool-i të kufizuar me `ExecutorService`. Seanca i përpunon kërkesat në rendin e marrjes. Një shkrues i vetëm për secilën lidhje dërgon përgjigjet dhe njoftimet nga e njëjta radhë.
- Klienti lexon mesazhet në sfond. Identifikuesi i kërkesës lidh një përgjigje me veprimin përkatës, ndërsa njoftimet e votimit i dorëzohen pamjes së duhur përmes `Platform.runLater`.
- Klienti ka afat për hapjen e lidhjes. Të dyja palët kanë afate për negocimin TLS dhe leximin nga socket-i. Klienti i autentikuar përdor `PING` për të vërejtur ndërprerjet kur lidhja është e papërdorur. Kur lidhja ndërpritet, klienti njofton për kërkesat e papërfunduara. Pas rilidhjes dhe hyrjes së re, merr gjendjen aktuale nga serveri. Nëse lidhja humbet gjatë votës, klienti kontrollon zgjedhjen e regjistruar për llogarinë e vet para një përpjekjeje tjetër.

Serveri ua dërgon përditësimet të gjitha seancave të lidhura që kanë të drejtë ta shohin mbledhjen. Kur disa ndryshime te e njëjta pikë konfirmohen pranë njëra-tjetrës, një njoftim mund t’i pasqyrojë së bashku. Përgjigjet dhe njoftimet mund të mbërrijnë në kohë të ndryshme. Për një pikë, klienti pranon gjendjen më të avancuar sipas rendit `PENDING → OPEN → CLOSED` dhe, për gjendje të njëjta, totalin më të madh. Votat e regjistruara ruhen dhe pika hapet një herë, prandaj ky rend mbron pamjen nga shfaqja e një rezultati më të vjetër.

## 5. Modeli ER

```mermaid
erDiagram
    USERS ||--o{ MEETINGS : "krijon"
    USERS ||--o{ MEETING_MEMBERS : "ftohet"
    MEETINGS ||--o{ MEETING_MEMBERS : "përfshin"
    MEETINGS ||--o{ AGENDA_ITEMS : "ka"
    AGENDA_ITEMS ||--o{ MATERIALS : "ka"
    AGENDA_ITEMS ||--o{ VOTES : "mbledh"
    MEETING_MEMBERS ||--o{ VOTES : "hedh"
    MEETINGS ||--o| MINUTES : "dokumenton"
    MINUTES ||--|{ DECISIONS : "përmban"
    AGENDA_ITEMS ||--o| DECISIONS : "prodhon"
    USERS o|--o{ AUDIT_LOG : "kryen"

    USERS {
        bigint id PK
        varchar username UK
        varchar full_name
        enum role
        boolean active
        varbinary password_salt
        varbinary password_hash
        int password_iterations
        datetime created_at
    }
    MEETINGS {
        bigint id PK
        varchar title
        varchar location
        datetime scheduled_at
        enum status
        bigint created_by FK
        datetime created_at
        datetime archived_at
    }
    MEETING_MEMBERS {
        bigint meeting_id PK, FK
        bigint member_id PK, FK
        datetime invited_at
        datetime attendance_confirmed_at
    }
    AGENDA_ITEMS {
        bigint id PK
        bigint meeting_id FK
        int position
        varchar title
        text description
        enum voting_status
        datetime voting_opened_at
        datetime voting_closed_at
    }
    MATERIALS {
        bigint id PK
        bigint agenda_item_id FK
        varchar file_name
        int size_bytes
        mediumblob content
        datetime uploaded_at
    }
    VOTES {
        bigint id PK
        bigint meeting_id FK
        bigint agenda_item_id FK
        bigint member_id FK
        enum choice
        datetime cast_at
    }
    MINUTES {
        bigint id PK
        bigint meeting_id FK, UK
        datetime generated_at
        mediumtext content
    }
    DECISIONS {
        bigint id PK
        bigint meeting_id FK
        bigint minutes_id FK
        bigint agenda_item_id FK, UK
        text description
        boolean approved
        int votes_for
        int votes_against
        int abstentions
    }
    AUDIT_LOG {
        bigint id PK
        bigint actor_id FK
        varchar action
        varchar entity_type
        bigint entity_id
        datetime occurred_at
    }
```

`MEETING_MEMBERS` ruan ftesën dhe kohën e konfirmimit, kur anëtari konfirmon pjesëmarrjen. `VOTES` ka kufizimin `UNIQUE (agenda_item_id, member_id)`. Dy çelësa të huaj të përbërë lidhin votën me pikën `(agenda_item_id, meeting_id)` dhe me ftesën `(meeting_id, member_id)`. Të dyja lidhjet i përkasin së njëjtës mbledhje. `DECISIONS` përdor të njëjtin parim për lidhjen me pikën dhe procesverbalin. Vendimi për një pikë dhe procesverbali për një mbledhje ruhen nga një herë. [Çelësat e huaj në MySQL](https://dev.mysql.com/doc/refman/8.4/en/create-table-foreign-keys.html)

Orët në bazën e të dhënave ruhen në UTC dhe paraqiten në zonën lokale në klient. Indekset për datën, gjendjen dhe çelësat e huaj mbështesin listimin e arkivit dhe leximin e votave. Kërkimi i nënvargut të titullit ose të tekstit të vendimit përdor parametra JDBC.

## 6. Sekuenca e votimit

```mermaid
sequenceDiagram
    autonumber
    actor A as Anëtari
    participant C as Klienti JavaFX
    participant S as Seanca TCP / Dispatcher
    participant V as VotingService
    participant D as MySQL / InnoDB
    participant H as VoteEventHub
    participant K as Seancat e autorizuara
    A->>C: Zgjedh Për, Kundër ose Abstenim
    C->>S: Request(requestId, VOTE, Cast(itemId, choice))
    S->>D: BEGIN në READ COMMITTED dhe kontrollo llogarinë
    S->>V: Regjistro votën për përdoruesin e seancës
    V->>D: Kontrollo mbledhjen, pikën dhe ftesën
    Note over V,D: Pika lexohet me FOR SHARE<br/>Mbyllja kërkon FOR UPDATE mbi të njëjtën pikë
    alt Roli, ftesa ose gjendja e pikës e ndalon votën
        V-->>S: Refuzim me kodin përkatës
        S->>D: ROLLBACK
        S-->>C: Response(requestId, kodi i refuzimit)
    else Lejohet tentativa
        V->>D: INSERT në VOTES
        alt Ekziston tashmë vota për këtë anëtar dhe pikë
            D-->>V: Shkelje e çelësit unik
            V-->>S: DUPLICATE_VOTE
            S->>D: ROLLBACK
            S-->>C: Response(requestId, DUPLICATE_VOTE)
        else Vota është unike
            V->>D: INSERT në AUDIT_LOG
            V-->>S: Vota dhe auditimi u shtuan
            S->>D: COMMIT
            D-->>S: Transaksioni u konfirmua
            S->>H: Shëno pikën si të ndryshuar
            par Përgjigjja individuale
                S-->>C: Response(requestId, OK)
            and Njoftimi nga serveri
                H->>D: Lexo gjendjen dhe totalet e konfirmuara
                D-->>H: VoteSnapshot
                H-->>K: VoteEvent(VoteSnapshot)
            end
        end
    end
```

## 7. Sinkronizimi dhe pasojat për korrektësinë

| Vendimi | Çfarë do të prishej pa të |
| --- | --- |
| Çdo seancë ekzekutohet në një worker të pool-it. Pool-i kufizon seancat aktive dhe ka kapacitet për të paktën dhjetë anëtarët dhe sekretarin. | Një thread i vetëm do t’i kryente votat njëra pas tjetrës. Krijimi i pakufizuar i thread-eve do t’i linte lidhjet e ngadalta të konsumonin burimet e serverit. |
| Çdo veprim ndryshues përdor një lidhje JDBC dhe një transaksion të vetin. | Ndarja e një lidhjeje JDBC midis thread-eve do të lejonte që një `commit` ose `rollback` të prekte veprimin e një klienti tjetër. |
| Vota merr lock-e të përbashkëta mbi llogarinë, mbledhjen dhe pikën. Mbyllja merr lock ekskluziv mbi të njëjtën pikë. Hapja e pikës së parë dhe finalizimi marrin lock ekskluziv mbi mbledhjen. Kontrolli i lejes dhe i gjendjes bëhet brenda transaksionit. | Dy votues të ndryshëm mund të kalojnë paralelisht kontrollin e gjendjes. Pa bashkërendimin e lock-eve, mbyllja mund të konfirmohej midis kontrollit të gjendjes dhe regjistrimit të një vote. Ndryshimi i rolit mund të ndërhynte pas kontrollit të lejes. |
| Lock-et merren sipas rendit llogari, mbledhje, pikë dhe ftesë, për rreshtat që i nevojiten veprimit. Mbyllja e një pike merr fillimisht lock të përbashkët mbi mbledhjen. Finalizimi pret transaksionet e asaj mbledhjeje dhe kontrollon që të gjitha pikat janë mbyllur. Kur MySQL kthen mbrapsht një transaksion për shkak të një deadlock-u, serveri mund ta riprovojë të gjithë transaksionin me një kufi tentativash. | Rendi i ndryshëm mund të krijonte cikle pritjeje. Finalizimi i pabashkërenduar mund të ruante rezultate ose konfirmime pjesëmarrjeje që ende po ndryshonin. |
| `UNIQUE (agenda_item_id, member_id)` vendos rezultatin e tentativave konkurruese të të njëjtit anëtar. Shkelja e këtij kufizimi bëhet refuzim i votës së dyfishtë. | Dy tentativa mund të kontrollonin njëkohësisht që s’ka votë dhe të shtonin nga një rresht. Një kontroll i zakonshëm para `INSERT`-it nuk e zëvendëson kufizimin. |
| Vota dhe auditimi konfirmohen së bashku. Rezultatet llogariten me një pyetje të vetme nga votat e konfirmuara në MySQL. | Dy transaksione mund të mbishkruanin një numërues në kujtesë ose serveri mund të numëronte një votë që më pas bëhet `rollback`. Auditimi i veçuar mund të regjistronte një veprim të parealizuar. |
| Seancat aktive dhe pikat me ndryshime ruhen në koleksione thread-safe me `ConcurrentHashMap`. Një publikues i vetëm kontrollon pikat e ndryshuara në interval të shkurtër dhe dërgon gjendjen më të fundit. Pikën e heq nga grupi para leximit, në mënyrë që një `commit` i ri gjatë leximit ta shënojë sërish. Kur leximi dështon, publikuesi e shënon pikën për ciklin pasues. | Regjistrimi dhe çregjistrimi i seancave do të garonin me publikimin. Heqja e pikës pas leximit mund të fshinte shenjimin e një vote të sapokonfirmuar. Njoftimi para `commit`-it mund të sillte rezultat të pakonfirmuar. |
| Çdo seancë ka një shkrues të vetëm dhe një radhë për deri në 16 korniza. Një `Semaphore` kufizon në 8 MiB bajtet e mbajtura për shkrim. Një `AtomicBoolean` bën që vetëm thirrja e parë e mbylljes të çregjistrojë seancën dhe të lirojë socket-in. | Shkrimi nga disa thread-e mund të ndërthurte bajtet. Një klient i ngadaltë mund të bllokonte përditësimin e klientëve të tjerë ose të rriste përdorimin e memories. Lexuesi, shkruesi dhe publikuesi mund të kërkojnë mbylljen njëkohësisht. |
| Në klient, kërkesat nga ndërfaqja dhe nga heartbeat-i marrin identifikues me `AtomicLong` dhe kalojnë nga një shkrues i vetëm. Mbyllja e socket-it plotëson kërkesat në pritje me gabim dhe ndalon heartbeat-in. | Një kërkesë e ndërfaqes dhe një `PING` mund të merrnin të njëjtin identifikues ose të ndërthurnin kornizat. Pas shkëputjes, një veprim mund të mbetej pa përgjigje në pamje. |
| Në klient, një lexues shpërndan mesazhet. Kërkesat në pritje lidhen me përgjigjet në një hartë thread-safe. Përditësimet e pamjes bëhen në JavaFX Application Thread. | Një përgjigje mund t’i jepej veprimit të gabuar në ndërfaqe. Ndryshimi i komponentëve JavaFX nga thread-i i rrjetit mund të shkaktonte gabime ose përditësime të paqëndrueshme. |

Kur një votë e merr e para lock-un e përbashkët të pikës, mbyllja pret deri në `commit` ose `rollback`. Një votë që e lexon pikën pasi mbyllja është konfirmuar merr refuzim. Kjo vlen edhe kur dy lidhje përdorin të njëjtën llogari dhe kur kërkesat vijnë nga procese të ndryshme.

Trigger-i `trg_votes_require_open` e lexon pikën me `FOR SHARE` edhe gjatë një `INSERT`-i të drejtpërdrejtë në MySQL. Kështu, mbyllja dhe futja e votës bashkërendohen mbi të njëjtin rresht edhe nëse thirrësi anashkalon shërbimin Java. Lock-u i përbashkët lejon që votat e anëtarëve të ndryshëm ta kontrollojnë njëkohësisht pikën. [Leximet me lock në InnoDB](https://dev.mysql.com/doc/refman/8.4/en/innodb-locking-reads.html)

## 8. Siguria dhe verifikimi

- Çdo veprim autorizohet sipas rolit aktual të llogarisë. Për lexim ose votim nga anëtari, serveri kontrollon gjithashtu ftesën dhe lidhjen e kërkuar me mbledhjen. Identiteti i votuesit merret nga seanca. Hyrja është veprimi që krijon seancën e autentikuar.
- Fjalëkalimet ruhen me `PBKDF2WithHmacSHA256`, salt të rastësishëm për llogari dhe numrin e iteracioneve krah hash-it. Llogaritë shembull aktivizohen pasi u caktohet fjalëkalim. Kredencialet e MySQL dhe konfigurimi i TLS merren nga ambienti i ekzekutimit.
- Serveri kontrollon identifikuesit, gjendjet, datat, gjatësinë e teksteve, emrat e skedarëve dhe madhësinë e materialeve. Parametrat e të dhënave i kalojnë SQL-së përmes `PreparedStatement`.
- Auditimi mbulon hyrjet, ndryshimet e llogarive dhe të roleve, publikimin e mbledhjes, ndryshimet e materialeve, konfirmimin e pjesëmarrjes, hapjen dhe mbylljen e votimit, pranimin e votës, procesverbalin dhe arkivimin. Regjistri i votës në audit përmban aktorin, pikën dhe kohën. Zgjedhja ruhet në tabelën e votave. Njoftimet e përbashkëta përmbajnë totalet.
- `WorkflowIT` përdor serverin TCP me TLS, MySQL dhe JUnit 5. Një barrierë nis dhjetë anëtarë të ndryshëm dhe nëntë tentativa shtesë nga e njëjta llogari. Testi kontrollon dhjetë pranime, nëntë refuzime, shpërndarjen e zgjedhjeve, auditimin, njoftimin te klienti dhe refuzimin pas mbylljes. [Testi integrues](../serveri/src/test/java/edu/fakulteti/projekti09/serveri/WorkflowIT.java)

## 9. Lidhja me literaturën e kursit

- `ch32.pdf`, §§32.5–32.8, 32.11 dhe 32.13–32.15. Përditësimi i pamjes me `Platform.runLater`, pool-i, shmangia e race conditions, radhët bllokuese dhe rendi i marrjes së lock-eve.
- `ch33.pdf`, §§33.2, 33.4 dhe 33.5. Lidhja TCP me `ServerSocket` dhe `Socket`, shërbimi i klientëve paralelë dhe transmetimi i objekteve të serializueshme.
- `ch40.pdf`, §§40.4–40.6. Ndarja klient–server–bazë të dhënash dhe ideja e njoftimit të nisur nga serveri. Në projekt, njoftimi udhëton si `VoteEvent` në të njëjtën lidhje TCP që përdor klienti për kërkesat.

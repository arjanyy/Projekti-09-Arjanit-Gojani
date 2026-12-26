# Projekti 09 — Struktura e projektit

`pom.xml` në rrënjë përcakton modulet, objektivin Java 25 dhe kodimin UTF-8. Maven ndërton fillimisht `protokolli`, pastaj modulet që e përdorin. Secili modul vendos kodin në `src/main/java` dhe testet në `src/test/java`. [Udhëzuesi i Maven për strukturën e dosjeve](https://maven.apache.org/guides/introduction/introduction-to-the-standard-directory-layout.html)

```text
Projekti-09-Arjanit-Gojani/
├── .gitignore
├── pom.xml
├── README.md
├── dokumentacioni/
│   ├── 01-arkitektura.md
│   ├── 02-struktura.md
│   ├── 07-rubrika.md
│   └── 08-mbrojtja.md
├── sql/
│   ├── 01-skema.sql
│   └── 02-te-dhenat-shembull.sql
├── protokolli/
│   ├── pom.xml
│   └── src/
│       ├── main/java/edu/fakulteti/projekti09/protokolli/
│       └── test/java/edu/fakulteti/projekti09/protokolli/
├── serveri/
│   ├── pom.xml
│   └── src/
│       ├── main/java/edu/fakulteti/projekti09/serveri/
│       └── test/java/edu/fakulteti/projekti09/serveri/
└── klienti/
    ├── pom.xml
    └── src/
        ├── main/java/edu/fakulteti/projekti09/klienti/
        └── main/resources/projekti09.css
```

| Dosja | Përgjegjësia |
| --- | --- |
| `protokolli/` | `Protocol` përcakton mesazhet `Serializable`, `MessageCodec` kodon kornizat, ndërsa `Tls` dhe `SocketClient` mbulojnë konfigurimin TLS dhe lidhjen që përdorin JavaFX dhe testet e integrimit. |
| `serveri/` | Pranimi i lidhjeve TLS, seancat, shërbimet, autorizimi dhe ruajtja e të dhënave. MySQL Connector/J 9.7.0 është varësi `runtime` e këtij moduli. [Dokumentacioni i MySQL Connector/J 9.7.0](https://dev.mysql.com/doc/relnotes/connector-j/en/news-9-7-0.html) |
| `klienti/` | Aplikacioni JavaFX, komunikimi me serverin dhe burimet e ndërfaqes. Maven zgjidh varësitë dhe bibliotekat e platformës për `javafx-controls`. [Udhëzuesi i OpenJFX për Maven](https://openjfx.io/openjfx-docs/maven) |
| `sql/` | `01-skema.sql` krijon tabelat në bazën e zgjedhur. `02-te-dhenat-shembull.sql` shton të dhënat për demonstrim. |
| `dokumentacioni/` | Arkitektura, struktura, lidhja me rubrikën dhe përgatitja për mbrojtje. |

Hyrja e serverit është `ServerMain`. Hyrja e klientit është `FacultyApp`, me pamjet `AdminPane`, `MeetingsPane` dhe `MeetingDialogs`. Komandat për nisjen e tyre janë te [README](../README.md).

## Ndërtimi

Nga rrënja e projektit ekzekutohet `mvn clean verify`. Surefire ekzekuton `MessageCodecTest` dhe `PasswordHasherTest`. Pasi përgatitet baza e testimit, komanda `mvn -Pteste-mysql clean verify` aktivizon edhe `WorkflowIT` në Failsafe. [JUnit 5 me Maven](https://docs.junit.org/5.14.5/running-tests/build-support.html), [Maven Failsafe](https://maven.apache.org/surefire/maven-failsafe-plugin/)

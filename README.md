# Projekti 09 — Mbledhjet dhe vendimet e fakultetit

**Projekt i Arjanit Gojanit** · [@arjanyy](https://github.com/arjanyy)

Aplikacion desktop JavaFX për ftesat, rendin e ditës, materialet, pjesëmarrjen, votimin, procesverbalet dhe arkivin. Serveri shërben klientët nëpërmjet TCP me TLS dhe ruan të dhënat në MySQL. Klientët e autorizuar marrin gjendjen dhe totalet e votimit nga serveri gjatë mbledhjes.

## [Provo votimin në shfletues ↗](https://arjanyy.github.io/Projekti-09-Arjanit-Gojani/)

Hap demonstrimin pa instalim dhe pa llogari. Zgjidh **Për**, **Kundër** ose **Abstenim** për secilën nga tri pikat, pastaj shtyp **Shiko procesverbalin** për të shkarkuar rezultatet. Me **Rifillo provën** mund të votosh përsëri.

Çdo vizitor provon një mbledhje të simuluar me nëntë vota shembull për secilën pikë. Vota jote qëndron vetëm në skedën e hapur deri në rifreskim. Demonstrimi funksionon edhe pa internet duke hapur `docs/index.html` nga [projekti i shkarkuar](https://github.com/arjanyy/Projekti-09-Arjanit-Gojani/archive/refs/heads/main.zip).

Për mbledhje me disa përdorues, ndiq udhëzimet më poshtë për aplikacionin JavaFX me server dhe MySQL.

## Si ta përdorësh

Shkarko projektin dhe hap dosjen e tij.

```bash
git clone https://github.com/arjanyy/Projekti-09-Arjanit-Gojani.git
cd Projekti-09-Arjanit-Gojani
```

Në instalimin e parë, ndiq hapat 1–4 pas ndërtimit me Maven. Për një demonstrim, importo edhe të dhënat shembull. Pastaj hap dy klientë që të provosh votimin si sekretar dhe si anëtar sipas hapit 5. Skedarët me fjalëkalime dhe certifikatat krijohen lokalisht.

## Parakushtet

- **JDK 25** për objektivin aktual të Maven dhe **Maven 3.9**. Komandat më poshtë përdorin Bash. Klienti JavaFX kërkon një mjedis grafik. Serveri mund të ekzekutohet pa ekran.
- **MySQL 8.4** me InnoDB dhe një llogari administrative për krijimin e bazës, trigger-it dhe llogarisë JDBC. U verifikua me MySQL 8.4.13.
- `keytool`, i cili vjen me JDK-në.

Nga rrënja e projektit kontrollo dhe ndërto modulet.

```bash
java -version
mvn -version
mvn clean install
```

Kur përdor JDK 17, cakto objektivin për atë ndërtim me `mvn -Dmaven.compiler.release=17 clean install`. Përdor të njëjtin JDK për nisjen e serverit dhe klientit.

## 1. Përgatit MySQL

Hyr në klientin MySQL me një llogari administrative. Në shembull përdoret `root`.

```bash
mysql -u root -p
```

```sql
CREATE DATABASE projekti09 CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'projekti09_app'@'127.0.0.1' IDENTIFIED BY RANDOM PASSWORD;
EXIT;
```

Ruaje fjalëkalimin që kthen MySQL për llogarinë e aplikacionit. Importo skemën një herë. Importi i dytë është fakultativ dhe shton demonstrimin me 12 llogari joaktive, dy mbledhje, materiale, vota dhe vendime të arkivuara.

```bash
mysql -u root -p projekti09 < sql/01-skema.sql
mysql -u root -p projekti09 < sql/02-te-dhenat-shembull.sql
```

Pas krijimit të tabelave, jepi llogarisë JDBC lejet që përdor serveri.

```bash
mysql -u root -p projekti09 <<'SQL'
GRANT SELECT, INSERT, UPDATE ON projekti09.* TO 'projekti09_app'@'127.0.0.1';
GRANT DELETE ON projekti09.meeting_members TO 'projekti09_app'@'127.0.0.1';
GRANT DELETE ON projekti09.agenda_items TO 'projekti09_app'@'127.0.0.1';
GRANT DELETE ON projekti09.materials TO 'projekti09_app'@'127.0.0.1';
SQL
```

Në terminalin e serverit cakto lidhjen JDBC. Kjo adresë supozon se MySQL dhe serveri i aplikacionit ekzekutohen në të njëjtin kompjuter.

```bash
export PROJECT09_DB_URL='jdbc:mysql://127.0.0.1:3306/projekti09?sslMode=REQUIRED'
export PROJECT09_DB_USER='projekti09_app'
read -r -s -p 'Fjalëkalimi i MySQL: ' PROJECT09_DB_PASSWORD; printf '\n'
export PROJECT09_DB_PASSWORD
```

## 2. Cakto administratorin

Në po atë terminal, cakto një fjalëkalim me të paktën 10 karaktere. `init-admin` aktivizon `demo_admin` nga të dhënat shembull ose krijon një llogari të re me atë emër në një skemë të zbrazët.

```bash
read -r -s -p 'Fjalëkalimi i administratorit: ' PROJECT09_ADMIN_PASSWORD; printf '\n'
export PROJECT09_ADMIN_PASSWORD
mvn -pl serveri exec:java -Dexec.args='init-admin demo_admin "Administratori i fakultetit"'
unset PROJECT09_ADMIN_PASSWORD
```

## 3. Përgatit certifikatën TLS

Krijo keystore-in me çelësin privat te serveri. Për një demonstrim në të njëjtin kompjuter, certifikata më poshtë mbulon `127.0.0.1` dhe `localhost`.

```bash
mkdir -p konfigurimi-lokal
chmod 700 konfigurimi-lokal
export PROJECT09_KEYSTORE="$PWD/konfigurimi-lokal/serveri.p12"
read -r -s -p 'Fjalëkalimi i keystore-it: ' PROJECT09_KEYSTORE_PASSWORD; printf '\n'
export PROJECT09_KEYSTORE_PASSWORD

keytool -genkeypair -alias projekti09 -keyalg RSA -keysize 2048 -validity 365 \
  -dname 'CN=localhost' -ext 'SAN=dns:localhost,ip:127.0.0.1' \
  -storetype PKCS12 -keystore "$PROJECT09_KEYSTORE" -storepass:env PROJECT09_KEYSTORE_PASSWORD

keytool -exportcert -rfc -alias projekti09 -keystore "$PROJECT09_KEYSTORE" \
  -storepass:env PROJECT09_KEYSTORE_PASSWORD -file konfigurimi-lokal/serveri.crt
```

Përdor të paktën gjashtë karaktere për fjalëkalimin e serverit. Klienti lexon automatikisht certifikatën publike nga `konfigurimi-lokal/serveri.crt`. Kur skedari mungon, klienti përdor verifikimin standard të Java-s. Për një server me certifikatë të vetën, kopjo te klientët vetëm `serveri.crt` përmes një kanali të sigurt. Mbaje çelësin privat `serveri.p12` në server. Për lidhje në rrjet, përfshi emrin DNS ose IP-në e serverit te `SAN` dhe cakto `PROJECT09_BIND` në adresën e serverit.

## 4. Nis serverin dhe klientin

Në terminalin e serverit, pas hapave të mëparshëm, ekzekuto komandën e mëposhtme. Adresa e parazgjedhur është `127.0.0.1`, porti `9443` dhe kapaciteti 32 seanca. I ndryshon me `PROJECT09_BIND`, `PROJECT09_PORT` dhe `PROJECT09_SESSIONS`.

```bash
mvn -pl serveri exec:java
```

Serveri mund ta lexojë konfigurimin lokal nga `konfigurimi-lokal/serveri.properties`, në formatin `EMRI=vlera`. Mbaje skedarin privat. Për lidhjen JDBC, serveri përdor grupin `PROJECT09_DB_URL`, `PROJECT09_DB_USER` dhe `PROJECT09_DB_PASSWORD` nga mjedisi kur të tre janë caktuar, përndryshe përdor grupin e plotë nga skedari. E njëjta rregull vlen për `PROJECT09_KEYSTORE` dhe `PROJECT09_KEYSTORE_PASSWORD`.

Në një terminal tjetër me mjedis grafik, nga e njëjta rrënjë, nis klientin. Kontrollo adresën dhe portin, pastaj fut emrin e përdoruesit dhe fjalëkalimin. Mund të nisësh disa klientë në terminale të veçanta.

```bash
mvn -pl klienti javafx:run
```

Formulari mund t’i marrë paraprakisht adresën dhe portin nga `PROJECT09_HOST` dhe `PROJECT09_PORT`. Me klientin në një kompjuter tjetër, ndërto projektin edhe atje dhe cakto adresën e serverit që përputhet me certifikatën.

Në JDK 25, JavaFX 17 mund të shfaqë paralajmërime për API-të native gjatë nisjes. Nisja e ndërfaqes dhe regjistrimi i një vote u verifikuan me këtë konfigurim.

## 5. Provo rrjedhën e punës

1. Hyr si administrator. Aktivizo `demo_sekretari` dhe anëtarët `demo_anetari01` deri te `demo_anetari10` duke u caktuar fjalëkalime. Nëse përdor bazën pa shembuj, krijo llogaritë dhe zgjidh rolet **Sekretar** dhe **Anëtar**.
2. Hyr si sekretar. Krijo një mbledhje, shto pika dhe materiale dhe fto anëtarët. Shtyp **Publiko thirrjen**. Mund të përdorësh edhe mbledhjen e planifikuar të demonstrimit.
3. Hyr si anëtar. Zgjidh mbledhjen, konfirmo pjesëmarrjen dhe shkarko materialin e një pike. Sekretari e hap votimin. Zgjidh **Për**, **Kundër** ose **Abstenim**. Seancat e autorizuara përditësojnë totalet automatikisht.
4. Sekretari mbyll çdo pikë, gjeneron procesverbalin dhe arkivon mbledhjen. Nga **Arkivi** kërko sipas titullit, tekstit të një vendimi ose datave të mbledhjes. Mund të shikosh vendimet dhe ta ruash procesverbalin si skedar teksti.

Kur lidhja ndërpritet, klienti kthehet te identifikimi dhe ruan adresën, portin dhe emrin e përdoruesit. Pas hyrjes së re, zgjedhja e votës që MySQL ka konfirmuar shfaqet te pika. Koha e mbledhjes paraqitet në zonën lokale të klientit. Procesverbali përdor UTC. Lejohen deri në 100 pika dhe 500 ftesa për mbledhje, si dhe 4 MiB për material.

## 6. Ekzekuto testet

```bash
mvn clean verify
```

Për provën integruese krijo një **bazë testimi të veçantë** përmes të njëjtit proces si te hapi 1 dhe importo `sql/01-skema.sql` në të. Testet krijojnë llogari dhe mbledhje me emra unikë në atë bazë. Aktivizo profilin pasi të caktosh llogarinë JDBC që ka qasje në bazën e testimit.

```bash
export PROJECT09_TEST_DB_URL='jdbc:mysql://127.0.0.1:3306/projekti09_test?sslMode=REQUIRED'
export PROJECT09_TEST_DB_USER='projekti09_test_app'
read -r -s -p 'Fjalëkalimi i MySQL për testim: ' PROJECT09_TEST_DB_PASSWORD; printf '\n'
export PROJECT09_TEST_DB_PASSWORD
mvn -Pteste-mysql clean verify
```

`WorkflowIT` nis serverin TLS në një port lokal të lirë dhe krijon certifikatën e provës me `keytool`. Testi kryesor nis 19 kërkesa nga një barrierë e përbashkët, me dhjetë identitete dhe nëntë tentativa shtesë nga i njëjti anëtar. Ai pret dhjetë pranime, nëntë refuzime të dublikatave dhe rezultatin 4 Për, 3 Kundër, 3 Abstenim. Verifikon edhe njoftimin te klienti vëzhgues, gjendjen në MySQL, auditimin dhe refuzimin pas mbylljes. Raportet prodhohen në `protokolli/target/surefire-reports`, `serveri/target/surefire-reports` dhe `serveri/target/failsafe-reports`.

## Dokumentacioni

- [Arkitektura dhe sinkronizimi](dokumentacioni/01-arkitektura.md)
- [Struktura dhe hyrjet e moduleve](dokumentacioni/02-struktura.md)
- [Harta e rubrikës së vlerësimit](dokumentacioni/07-rubrika.md)
- [25 pyetje dhe përgjigje për mbrojtjen](dokumentacioni/08-mbrojtja.md)

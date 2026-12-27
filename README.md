# LOQUI

LOQUI is a JavaFX messenger with private chats, groups, live presence and calls.
The desktop client uses a blue Messenger-inspired theme. Its logo appears only
on the sign-in and registration screens. The repository name, Java packages,
Maven artifact and configuration keys retain their original technical names.

## Files and images

In a private chat or group, select the paperclip, choose one file (up to 10 MiB)
and confirm the recipient. Click a JPEG or PNG thumbnail to enlarge it. Choose
**Enregistrer…** to save the original file. Other formats, including photos
too large to preview, are available as downloads. LOQUI never launches a
downloaded file automatically.

Update the server and all clients together. The server adds a nullable
`fichier.payload` column to SQLite at startup. Original files remain in the
server database with their messages, so allow enough disk space for uploads
and backups. Downloads require conversation membership. Transfers use the
existing chat port and share its lack of transport encryption. Use a trusted
network and avoid sensitive files.

## Voice messages

In a private chat or group, click the microphone to start recording.
Choose **Arrêter** or wait for the 12-second limit. Use Play to preview,
**Envoyer** to send or **Annuler** to discard. Recording never sends automatically.
A text draft stays in the composer. Click Play in a message to listen.

Update and restart the server and all clients together before testing.
Older clients can display encoded audio as text and older servers reject
long group notes. Voice notes use Java Sound and the existing message history,
with the same access controls and transport limitations as text. Audio is
compressed to 8 kHz mono ADPCM to fit the 64 KiB private message limit.
No extra port or database migration is needed.

## Desktop accounts and groups

Use JDK 21 and Maven. Start one server with `scripts\start-server.cmd` and
launch each client with `scripts\start-client.cmd <server-ip> 5000`.
For local development `mvn javafx:run` opens the same authentication screen.
Deploy matching client and server builds together. The chat server also starts
the authenticated call service on TCP 6000. Leave that port free. The
standalone CallServer is a loopback demo and cannot host database groups.

Use **Créer un compte** to register a name, email, optional phone with country
code and a password of 10–256 characters. Registration starts a session.
Sign in with email or the registered phone. **Déconnexion** ends chat and
call access. Use **+ Contact** to search the directory by display name or
ID. New desktop additions save both directions. Old directed entries remain
directed. If an earlier private conversation was with an unsaved account,
add that contact to reopen its history.

Click **Voir mon profil** below your name in the sidebar to see your account ID,
email and phone. Select a JPEG or PNG (up to 10 MB and 40 megapixels), check
the centered crop and select **Enregistrer**. The back arrow discards a preview.
To revert to your initial, choose **Retirer la photo** and save. Saved contacts and members of
shared groups can see your photo. Changes and removals appear in open chats,
contact lists and group messages. The group header previews up to three other
members. Click it for the full list. The server checks access on each photo
update and keeps email and phone out of avatar events. Photos are not listed
in the account directory. Anyone who adds you as a contact becomes a mutual
contact without a separate approval step.

Select **Groupe**, enter a name and check the participants. The creator is
included automatically. The existing protocol supports up to 256 invitees.
Online members receive the new group immediately. Offline members reload
their groups on login. Group chat shows the last 500 messages and allows
4,096 characters per message. Call registration requires an active chat
session and distinguishes people with the same name by their account ID.

**Before upgrading**, stop the server and back up the SQLite database securely.
The first startup hashes legacy plaintext passwords in the schema transaction.
The password_version column prevents repeat hashing. Passwords use PBKDF2
with HMAC-SHA256, 600,000 iterations and a fresh 16-byte salt. New inserts
check email without case sensitivity and normalized phone uniqueness.
Backups can still contain legacy credentials. Protect or retire them according
to your retention policy. Transport is unencrypted. Use disposable credentials
on an isolated test network until secure transport is deployed.

## Private messaging

The JavaFX client authenticates through the existing socket server, loads database-backed
contacts, and uses the additive `CHAT_*` protocol for private message delivery and history.
Messages are persisted in SQLite before the server acknowledges them; offline messages remain
available when the conversation is reopened. `PERSISTED` means SQLite accepted the message,
while `DELIVERED` means the recipient received it through the socket or retrieved it from
history. Opening history marks every received unread message in the conversation read and
marks the messages actually returned by that history page delivered. Pagination limits the
returned page to 500 messages but does not prevent read-status cleanup. The existing console
commands (`/msg`, `/history`, and `/unread`) remain supported.

The server runs additive SQLite schema migrations at startup. By default it uses
`whatsapp.db` in its working directory. For isolated local runs, set the JVM property
`-Dwhatsapp.database.path=/absolute/path/to/whatsapp.db`; do not point this at a production
database for tests. The automated messaging integration tests use temporary databases.

Run the test suite with:

```sh
mvn test
```

On a graphical desktop, include the JavaFX dialog regression with
`mvn test "-Dwhatsapp.test.desktop=true"`.

## Local network configuration

The chat server binds to `0.0.0.0` by default, which accepts connections on every local
IPv4 interface. The JavaFX client and console client default to `localhost`, which is
appropriate only when the client and server run on the same computer.

The shared JVM properties are:

- `whatsapp.server.host`: server bind address for the server, or destination address for
  a client.
- `whatsapp.server.port`: TCP port for both server and client. The default is `5000`.

The Windows scripts use Maven's `exec` plugin and avoid a manually assembled Java
classpath:

```cmd
scripts\start-server.cmd
scripts\start-server.cmd 0.0.0.0 5000

scripts\start-client.cmd 192.168.1.42 5000
scripts\start-console-client.cmd 192.168.1.42 5000
```

The first server argument is the bind address and the second is the port. The client
arguments are the server IP address and port. Without arguments, the server listens on
`0.0.0.0:5000`, while clients use `localhost:5000`.

For a manual Maven launch, use:

```sh
mvn -q compile exec:java -Dexec.mainClass=com.whatsapp.server.Server \
  -Dwhatsapp.server.host=0.0.0.0 -Dwhatsapp.server.port=5000

mvn -q compile exec:java -Dexec.mainClass=com.whatsapp.ui.UiLauncher \
  -Dwhatsapp.server.host=192.168.1.42 -Dwhatsapp.server.port=5000
```

### Linux Mint client with a Windows server

Run one server on Windows and leave the server terminal open. For a test on a
trusted LAN, use disposable accounts. In the examples below replace
`192.168.1.42` with the Windows Ethernet or Wi-Fi IPv4 address from `ipconfig`.

On Windows, run these commands in **separate** terminals at the project root
with Maven and JDK 21 on PATH. The explicit address limits the server to the
LAN interface. The local client uses the same address.

```cmd
scripts\start-server.cmd 192.168.1.42 5000
scripts\start-client.cmd 192.168.1.42 5000
```

On Linux Mint with Git, JDK 21 and Maven installed, use the same Git revision.
For a first checkout run

```bash
git clone --branch Karim-Taks --single-branch https://github.com/Brando-karim/Java-Whatsapp.git
cd Java-Whatsapp
```

For an existing clean checkout, run `git fetch origin`, `git switch Karim-Taks`
and `git pull --ff-only origin Karim-Taks` instead. Check that `mvn -version`
reports Java 21. From the Linux desktop terminal run

```bash
git rev-parse --short HEAD
mvn -version
bash scripts/start-client.sh 192.168.1.42 5000
```

Use **different** accounts on the two computers. The database stays on
Windows. The first launch needs access to Maven Central. If the connection
fails, check both ports from Mint with `nc -vz 192.168.1.42 5000` and
`nc -vz 192.168.1.42 6000` if netcat is available. Check the firewall and
guest Wi-Fi isolation. Exchange messages in both directions, create a group,
and replace then remove a photo while the other client keeps the chat open.
Log out, confirm the offline indicator and reconnect to check history.

### Windows Firewall on the server computer

Check the current network category with `Get-NetConnectionProfile` in PowerShell.
Only test on a trusted LAN. A Private-only rule is inactive if Windows currently
classifies the Ethernet connection as Public. If an exception is needed,
limit it to the laptop's IPv4 address and remove it after testing. For example,
in an administrator PowerShell window, replace both sample addresses and the
interface alias with your own values. Use the active profile for that interface.

```powershell
New-NetFirewallRule -DisplayName "LOQUI Mint test" -Direction Inbound -Action Allow -Protocol TCP -LocalPort 5000,6000 -InterfaceAlias "Ethernet" -LocalAddress 192.168.1.42 -RemoteAddress 192.168.1.43 -Profile Public
# Run after the test
Remove-NetFirewallRule -DisplayName "LOQUI Mint test"
```

See [Microsoft's firewall rule parameters](https://learn.microsoft.com/en-us/powershell/module/netsecurity/new-netfirewallrule).
For a trusted Private network where the entire subnet should have access, an
administrator can instead create the following rule:

```cmd
netsh advfirewall firewall add rule name="LOQUI chat" ^
  dir=in action=allow protocol=TCP localport=5000,6000 remoteip=localsubnet profile=private
```

Remove the rule when it is no longer needed:

```cmd
netsh advfirewall firewall delete rule name="LOQUI chat"
```

The server computer must be on the same LAN as the clients. Find its local IPv4 address
with `ipconfig`, then give that address to each client. Do not expose the server directly
to the public internet; the current protocol does not use TLS.

### Two-computer verification

The automated suite verifies local socket behavior, simultaneous sessions, disconnects,
and reconnects, but it does not prove communication across two physical computers.
For a real LAN test:

1. Start the server on computer A with `scripts\start-server.cmd`.
2. Allow private LAN inbound TCP 5000 and 6000 on computer A.
3. Run `ipconfig` on computer A and copy its private IPv4 address.
4. Start the JavaFX client on computer B with
   `scripts\start-client.cmd <server-ip> 5000`.
5. Connect with two distinct accounts and verify authentication, contacts, presence,
   private messaging, disconnect, and reconnect.
6. On B, check both ports with PowerShell `Test-NetConnection <server-ip> -Port 5000`
   and `Test-NetConnection <server-ip> -Port 6000`. Check Wi-Fi client isolation
   and network routing if either connection fails.
7. Register four test users, create a group, verify delivery to all members,
   restart the server and check history. Confirm two-way microphone, speaker
   and webcam operation in private and group calls on separate computers.

The server's `0.0.0.0` bind address is not a destination address. Clients must use the
server computer's actual LAN address.

## Database persistence

`CreationTables.creerTablesOuLever()` runs the additive schema migration at startup.
The migration preserves existing `utilisateur`, `message`, and `fichier` rows while adding
the following database capabilities:

- `utilisateur.telephone` stores a normalized international phone number and has a
  partial unique index. Existing email accounts remain valid, and email authentication
  continues to work. `email` is nullable so new phone-based accounts do not require an
  email address.
- `utilisateur.photo_profil` stores a tagged Base64 thumbnail (160 × 160 RGB)
  for desktop uploads. Legacy paths remain untouched until a new photo is saved.
  The desktop never opens paths supplied by the server. `nom` remains the display name.
- `contact` stores directed user-to-user relationships with a composite primary key,
  foreign keys, and a contact-id index. `UtilisateurDAOImpl` exposes add, remove,
  lookup, and list operations.
- `fichier` stores attachment metadata for messages: file name, legacy format, MIME type,
  file size, storage reference, attachment type, message ID, and sender ID. Message and
  sender relationships use foreign keys. Existing `fichier` rows are copied to the
  migrated table and receive the legacy `format` as `mime_type` and `chemin` as
  `storage_reference`.

`UtilisateurDAOImpl.rechercherParTelephone()` normalizes spaces, parentheses, hyphens,
and `00` prefixes before lookup. `modifierProfil()` updates display name, phone number,
and profile-picture reference. `FichierDAOImpl` exposes retrieval by message and sender.

The existing `afficherContactsExcluant()` behavior remains available for server
compatibility; explicit relationship queries use `afficherContacts()`.
# Java-Whatsapp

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
mvn -q exec:java -Dexec.mainClass=com.whatsapp.server.Server \
  -Dwhatsapp.server.host=0.0.0.0 -Dwhatsapp.server.port=5000

mvn -q exec:java -Dexec.mainClass=com.whatsapp.ui.UiLauncher \
  -Dwhatsapp.server.host=192.168.1.42 -Dwhatsapp.server.port=5000
```

### Windows Firewall on the server computer

Use a private-network inbound rule for TCP port 5000. An administrator can create it with:

```cmd
netsh advfirewall firewall add rule name="Java WhatsApp chat" ^
  dir=in action=allow protocol=TCP localport=5000 profile=private
```

Remove the rule when it is no longer needed:

```cmd
netsh advfirewall firewall delete rule name="Java WhatsApp chat"
```

The server computer must be on the same LAN as the clients. Find its local IPv4 address
with `ipconfig`, then give that address to each client. Do not expose the server directly
to the public internet; the current protocol does not use TLS.

### Two-computer verification

The automated suite verifies local socket behavior, simultaneous sessions, disconnects,
and reconnects, but it does not prove communication across two physical computers.
For a real LAN test:

1. Start the server on computer A with `scripts\start-server.cmd`.
2. Allow TCP 5000 in Windows Firewall on computer A.
3. Run `ipconfig` on computer A and copy its private IPv4 address.
4. Start the JavaFX client on computer B with
   `scripts\start-client.cmd <server-ip> 5000`.
5. Connect with two distinct accounts and verify authentication, contacts, presence,
   private messaging, disconnect, and reconnect.
6. Repeat from a third computer if more than two clients are required.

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
- `utilisateur.photo_profil` stores a path or storage reference to an image outside
  SQLite. `nom` remains the display name.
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
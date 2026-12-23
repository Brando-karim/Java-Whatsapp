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
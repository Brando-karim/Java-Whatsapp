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
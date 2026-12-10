
package com.whatsapp.server;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;

public class ClientHandler implements Runnable {

    private final Socket clientSocket;
    private final ClientManager clientManager;

    private String username;
    private PrintWriter output;
    private boolean registered = false;

    public ClientHandler(Socket socket, ClientManager clientManager) {
        this.clientSocket = socket;
        this.clientManager = clientManager;
    }

    // Envoyer un message à ce client.
    public synchronized void sendMessage(String message) {
        if (output != null) {
            output.println(message);
        }
    }

    @Override
    public void run() {

        try (
            BufferedReader input = new BufferedReader(
                new InputStreamReader(clientSocket.getInputStream())
            );
            PrintWriter writer = new PrintWriter(
                clientSocket.getOutputStream(), true
            )
        ) {

            output = writer;

            // Première ligne : username.
            username = input.readLine();

            if (username == null || username.isBlank()) {
                return;
            }

            // Enregistrer l'utilisateur.
            if (!clientManager.addClient(username, this)) {
                sendMessage("ERREUR : Username déjà utilisé.");
                return;
            }

            registered = true;
            sendMessage("Bienvenue " + username + " !");

            String message;

            while ((message = input.readLine()) != null) {

                // Format : /msg destinataire contenu
                if (message.startsWith("/msg ")) {

                    String[] parts = message.split(" ", 3);

                    if (parts.length < 3) {
                        sendMessage("UTILISATION : /msg Bob Bonjour");
                        continue;
                    }

                    String recipient = parts[1];
                    String content = parts[2];

                    ClientHandler target =
                            clientManager.getClient(recipient);

                    if (target == null) {
                        sendMessage("ERREUR : Utilisateur non connecté.");
                    } else {
                        target.sendMessage(
                            "[Message de " + username + "] " + content
                        );

                        sendMessage("Message envoyé à " + recipient);
                    }

                } else {
                    sendMessage("Commande inconnue.");
                }
            }

        } catch (IOException e) {

            System.out.println("Erreur client : " + e.getMessage());

        } finally {

            if (registered) {
                clientManager.removeClient(username, this);
            }

            try {
                clientSocket.close();
            } catch (IOException e) {
                System.out.println("Erreur fermeture socket.");
            }
        }
    }
}

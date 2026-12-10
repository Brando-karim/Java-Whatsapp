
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

    public ClientHandler(Socket socket, ClientManager clientManager) {
        this.clientSocket = socket;
        this.clientManager = clientManager;
    }

    @Override
    public void run() {

        try (
            BufferedReader input = new BufferedReader(
                new InputStreamReader(clientSocket.getInputStream())
            );

            PrintWriter output = new PrintWriter(
                clientSocket.getOutputStream(), true
            )
        ) {

            System.out.println("Thread actif : "
                    + Thread.currentThread().getName());

            // Première ligne envoyée par le client : son nom.
            username = input.readLine();

            if (username == null || username.isBlank()) {
                return;
            }

            // Enregistrer le client dans ClientManager.
            clientManager.addClient(username, this);

            output.println("Bienvenue " + username + " !");

            String message;

            // Continuer à recevoir les messages jusqu'à la déconnexion.
            while ((message = input.readLine()) != null) {

                System.out.println(username + " : " + message);

                output.println("Message reçu !");
            }

        } catch (IOException e) {

            System.out.println("Erreur client : " + e.getMessage());

        } finally {

            // Retirer l'utilisateur lorsqu'il se déconnecte.
            if (username != null && !username.isBlank()) {
                clientManager.removeClient(username);
            }

            try {
                clientSocket.close();
            } catch (IOException e) {
                System.out.println("Erreur lors de la fermeture du socket.");
            }
        }
    }
}

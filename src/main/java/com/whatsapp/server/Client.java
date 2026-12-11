
package com.whatsapp.server;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;

public class Client {

    public static void main(String[] args) {

        try (
            Socket socket = new Socket("localhost", 5000);

            BufferedReader keyboard = new BufferedReader(
                new InputStreamReader(System.in)
            );

            BufferedReader input = new BufferedReader(
                new InputStreamReader(socket.getInputStream())
            );

            PrintWriter output = new PrintWriter(
                socket.getOutputStream(), true
            )
        ) {

            // 1. Saisir le username.
            System.out.print("Entre ton nom : ");
            String username = keyboard.readLine();

            if (username == null || username.isBlank()) {
                System.out.println("Username invalide.");
                return;
            }

            output.println(username);

            // 2. Attendre la réponse du serveur.
            String response = input.readLine();

            if (response == null) {
                System.out.println("Le serveur a fermé la connexion.");
                return;
            }

            System.out.println(response);

            if (response.startsWith("ERREUR")) {
                return;
            }

            System.out.println("Connecté !");
            System.out.println("/users : afficher les utilisateurs");
            System.out.println("/msg Bob Salut Bob !");
            System.out.println("exit : quitter");

            // 3. Thread de réception.
            Thread receiver = new Thread(() -> {
                try {
                    String message;

                    while ((message = input.readLine()) != null) {
                        System.out.println("\n" + message);
                    }

                    System.out.println("\nConnexion au serveur terminée.");

                } catch (IOException e) {
                    System.out.println("Connexion interrompue.");
                }
            });

            receiver.setDaemon(true);
            receiver.start();

            // 4. Envoyer les commandes.
            String message;

            while ((message = keyboard.readLine()) != null) {

                if (message.equalsIgnoreCase("exit")) {
                    break;
                }

                output.println(message);
            }

        } catch (IOException e) {
            System.out.println("Erreur : " + e.getMessage());
        }
    }
}

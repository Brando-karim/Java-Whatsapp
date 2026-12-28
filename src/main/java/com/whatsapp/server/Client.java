
package com.whatsapp.server;

import com.whatsapp.network.NetworkConfig;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;

public class Client {

    public static final String DEFAULT_HOST = "localhost";
    public static final int DEFAULT_PORT = 5000;

    public static void main(String[] args) {

        try (
                Socket socket = new Socket(
                        NetworkConfig.readHost(DEFAULT_HOST),
                        NetworkConfig.readPort(DEFAULT_PORT));

                BufferedReader keyboard = new BufferedReader(
                        new InputStreamReader(System.in));

                BufferedReader input = new BufferedReader(
                        new InputStreamReader(socket.getInputStream()));

                PrintWriter output = new PrintWriter(
                        socket.getOutputStream(), true)
        ) {

            // =================================
            // 1. AUTHENTIFICATION
            // =================================

            System.out.print("Entre ton email : ");
            String email = keyboard.readLine();

            System.out.print("Entre ton mot de passe : ");
            String password = keyboard.readLine();

            if (email == null || password == null
                    || email.isBlank() || password.isBlank()) {

                System.out.println("Email ou mot de passe invalide.");
                return;
            }

            // Envoyer les identifiants au serveur.
            output.println(email);
            output.println(password);

            // Attendre la réponse du serveur.
            String response = input.readLine();

            if (response == null) {

                System.out.println(
                        "Le serveur a fermé la connexion."
                );

                return;
            }

            System.out.println(response);

            // Arrêter si l'authentification échoue.
            if (response.startsWith("ERREUR")) {
                return;
            }

            System.out.println("Connexion réussie !");

            // =================================
            // 2. COMMANDES DISPONIBLES
            // =================================

            System.out.println("\nCommandes disponibles :");
            System.out.println("/users : afficher les utilisateurs connectés");
            System.out.println("/msg Bob Bonjour Bob : envoyer un message privé");
            System.out.println("exit : quitter");

            // =================================
            // 3. THREAD DE RECEPTION
            // =================================

            Thread receiver = new Thread(() -> {

                try {

                    String message;

                    while ((message = input.readLine()) != null) {

                        System.out.println("\n" + message);
                    }

                    System.out.println(
                            "\nConnexion au serveur terminée."
                    );

                } catch (IllegalArgumentException e) {

                    System.out.println(
                            "Configuration réseau invalide : " + e.getMessage()
                    );
                } catch (IOException e) {

                    System.out.println(
                            "Connexion interrompue."
                    );
                }
            });

            receiver.setDaemon(true);
            receiver.start();

            // =================================
            // 4. ENVOI DES COMMANDES
            // =================================

            String message;

            while ((message = keyboard.readLine()) != null) {

                output.println(message);

                if (message.equalsIgnoreCase("exit")) {
                    break;
                }
            }

        } catch (IOException e) {

            System.out.println(
                    "Erreur : " + e.getMessage()
            );
        }
    }
}

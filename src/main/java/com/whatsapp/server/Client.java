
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

            // Envoyer le username au serveur.
            System.out.print("Entre ton nom : ");
            String username = keyboard.readLine();

            output.println(username);

            // Thread indépendant pour recevoir les messages.
            Thread receiver = new Thread(() -> {

                try {
                    String response;

                    while ((response = input.readLine()) != null) {
                        System.out.println("\n" + response);
                    }

                } catch (IOException e) {
                    System.out.println("Connexion au serveur terminée.");
                }
            });

            receiver.setDaemon(true);
            receiver.start();

            System.out.println("Connecté !");
            System.out.println("Pour envoyer un message privé :");
            System.out.println("/msg Bob Salut Bob !");
            System.out.println("Tape exit pour quitter.");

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

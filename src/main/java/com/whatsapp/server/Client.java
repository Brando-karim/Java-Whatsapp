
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

            // Envoyer le nom de l'utilisateur au serveur.
            System.out.print("Entre ton nom : ");
            String username = keyboard.readLine();

            output.println(username);

            System.out.println(input.readLine());

            System.out.println("Tu peux maintenant envoyer des messages.");
            System.out.println("Tape exit pour quitter.");

            String message;

            while ((message = keyboard.readLine()) != null) {

                if (message.equalsIgnoreCase("exit")) {
                    break;
                }

                output.println(message);

                String response = input.readLine();

                System.out.println("Serveur : " + response);
            }

        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}

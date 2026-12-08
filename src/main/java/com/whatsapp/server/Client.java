
package com.whatsapp.server;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;

public class Client {

    public static void main(String[] args) {

        try {
            Socket socket = new Socket("localhost", 5000);

            System.out.println("Connexion réussie !");

            PrintWriter output = new PrintWriter(
                    socket.getOutputStream(), true
            );

            BufferedReader input = new BufferedReader(
                    new InputStreamReader(socket.getInputStream())
            );

            output.println("Bonjour serveur !");

            String response = input.readLine();

            System.out.println("Réponse du serveur : " + response);

            socket.close();

        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}

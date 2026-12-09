
package com.whatsapp.server;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;

public class Server {

    public static void main(String[] args) {

        // Un seul gestionnaire partagé par toutes les connexions.
        ClientManager clientManager = new ClientManager();

        try (ServerSocket serverSocket = new ServerSocket(5000)) {

            System.out.println("Serveur démarré !");
            System.out.println("En attente des clients...");

            while (true) {

                Socket clientSocket = serverSocket.accept();

                System.out.println("Nouveau client connecté !");

                // Transmettre le même ClientManager à chaque ClientHandler.
                ClientHandler handler =
                        new ClientHandler(clientSocket, clientManager);

                Thread thread = new Thread(handler);
                thread.start();
            }

        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}

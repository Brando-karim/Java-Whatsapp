
package com.whatsapp.server;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;

public class Server {

    public static void main(String[] args) {

        ClientManager clientManager = new ClientManager();

        ExecutorService threadPool = new ThreadPoolExecutor(
                10,
                10,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(50));

        try (ServerSocket serverSocket = new ServerSocket(5000)) {

            System.out.println("Serveur démarré !");
            System.out.println("En attente des clients...");

            while (true) {

                Socket clientSocket = serverSocket.accept();

                System.out.println("Nouveau client connecté !");

                ClientHandler handler = new ClientHandler(clientSocket, clientManager);

                try {
                    threadPool.execute(handler);

                } catch (RejectedExecutionException e) {

                    System.out.println("Serveur indisponible : connexion refusée.");

                    clientSocket.close();
                }
            }

        } catch (IOException e) {

            System.out.println("Erreur du serveur : " + e.getMessage());

        } finally {

            threadPool.shutdownNow();
            System.out.println("Serveur arrêté.");
        }
    }
}

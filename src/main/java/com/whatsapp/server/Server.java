
package com.whatsapp.server;

import com.whatsapp.DAO.CreationTables;

import java.io.IOException;
import java.sql.SQLException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;

public class Server {

    public static void main(String[] args) {

        try {
            CreationTables.creerTablesOuLever();
        } catch (SQLException e) {
            System.err.println("Unable to initialize the messaging database: " + e.getMessage());
            return;
        }

        ClientManager clientManager = new ClientManager();

        ExecutorService threadPool = new ThreadPoolExecutor(
                10,
                10,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(50));

        int port = Integer.getInteger("whatsapp.server.port", 5000);
        try (ServerSocket serverSocket = new ServerSocket(port)) {

            System.out.println("Serveur démarré sur le port " + port + " !");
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

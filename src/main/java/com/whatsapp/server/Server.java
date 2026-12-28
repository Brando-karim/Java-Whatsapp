
package com.whatsapp.server;

import com.whatsapp.DAO.CreationTables;
import com.whatsapp.call.CallServer;
import com.whatsapp.network.NetworkConfig;

import java.io.IOException;
import java.sql.SQLException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.UnknownHostException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;

public class Server {

    public static final String DEFAULT_HOST = "0.0.0.0";
    public static final int DEFAULT_PORT = 5000;

    public static void main(String[] args) {

        try {
            CreationTables.creerTablesOuLever();
        } catch (SQLException e) {
            System.err.println("Unable to initialize the messaging database: " + e.getMessage());
            return;
        }

        ClientManager clientManager = new ClientManager();

        CallServer calls = new CallServer(CallServer.DEFAULT_PORT,
                CallServer.DEFAULT_CALL_TIMEOUT_MILLIS, clientManager);

        ExecutorService threadPool = new ThreadPoolExecutor(
                10,
                10,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(50));

        try {
            String host = NetworkConfig.readHost(DEFAULT_HOST);
            int port = NetworkConfig.readPort(DEFAULT_PORT);
            try (ServerSocket serverSocket = new ServerSocket(
                    port, 50, InetAddress.getByName(host))) {

                try {
                    calls.start(InetAddress.getByName(host));
                } catch (IOException unavailable) {
                    System.err.println("Calls unavailable: " + unavailable.getMessage());
                }
                System.out.println("Serveur démarré sur " + host + ":" + port + " !");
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
            }
        } catch (UnknownHostException e) {

            System.out.println("Adresse serveur invalide : " + e.getMessage());

        } catch (IllegalArgumentException e) {

            System.out.println("Configuration réseau invalide : " + e.getMessage());

        } catch (IOException e) {

            System.out.println("Erreur du serveur : " + e.getMessage());

        } finally {

            calls.stop();
            threadPool.shutdownNow();
            System.out.println("Serveur arrêté.");
        }
    }
}


package com.whatsapp.server;

import com.whatsapp.DAO.UtilisateurDAOImpl;
import com.whatsapp.model.StatutUtilisateur;
import com.whatsapp.model.Utilisateur;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;

public class ClientHandler implements Runnable {

    private final Socket clientSocket;
    private final ClientManager clientManager;

    private final UtilisateurDAOImpl utilisateurDAO = new UtilisateurDAOImpl();

    private String username;
    private int userId;
    private PrintWriter output;
    private boolean registered = false;
    private Utilisateur utilisateur;

    public ClientHandler(Socket socket, ClientManager clientManager) {
        this.clientSocket = socket;
        this.clientManager = clientManager;
    }

    public String getUsername() {
        return username;
    }

    public synchronized void sendMessage(String message) {
        if (output != null) {
            output.println(message);
        }
    }

    @Override
    public void run() {
        try (
                BufferedReader input = new BufferedReader(
                        new InputStreamReader(clientSocket.getInputStream()));
                PrintWriter writer = new PrintWriter(
                        clientSocket.getOutputStream(), true)
        ) {
            output = writer;

            // 1. Authentification
            String email = input.readLine();
            String password = input.readLine();

            if (email == null || password == null
                    || email.isBlank() || password.isBlank()) {
                sendMessage("ERREUR : Identifiants invalides.");
                return;
            }

            utilisateur = utilisateurDAO.rechercherParEmail(email);

            if (utilisateur == null
                    || !utilisateur.getMotdepasse().equals(password)) {
                sendMessage("ERREUR : Email ou mot de passe incorrect.");
                return;
            }

            // Récupérer l'identifiant et le nom
            userId = utilisateur.getId();
            username = utilisateur.getNom();

            // 2. Vérifier si l'utilisateur est déjà connecté grâce à son ID
            if (!clientManager.addClient(userId, this)) {
                sendMessage("ERREUR : Utilisateur déjà connecté.");
                return;
            }

            registered = true;

            // 3. Mettre à jour le statut dans la base
            utilisateur.setStatut(StatutUtilisateur.CONNECTE);
            utilisateurDAO.modifier(utilisateur);

            sendMessage("Bienvenue " + username + " !");

            clientManager.broadcast(
                    "[INFO] " + username + " a rejoint le serveur.",
                    this);

            // 4. Traiter les commandes du client
            String message;

            while ((message = input.readLine()) != null) {

                if (message.equalsIgnoreCase("/users")) {

                    var users = clientManager.getConnectedUsernames();
                    sendMessage("Utilisateurs connectés : " + users);

                } else if (message.startsWith("/msg ")) {

                    String[] parts = message.split(" ", 3);

                    if (parts.length < 3
                            || parts[1].isBlank()
                            || parts[2].isBlank()) {
                        sendMessage("UTILISATION : /msg ID Bonjour");
                        continue;
                    }

                    int recipientId;

                    try {
                        recipientId = Integer.parseInt(parts[1]);
                    } catch (NumberFormatException e) {
                        sendMessage("ERREUR : L'ID du destinataire doit être un nombre.");
                        continue;
                    }

                    String content = parts[2];

                    ClientHandler target = clientManager.getClient(recipientId);

                    if (target == null) {
                        sendMessage("ERREUR : Utilisateur non connecté.");
                    } else {
                        target.sendMessage(
                                "[Message de " + username + "] " + content);

                        sendMessage(
                                "Message envoyé à l'utilisateur ID " + recipientId);
                    }

                } else if (message.equalsIgnoreCase("exit")) {
                    break;

                } else {
                    sendMessage("Commande inconnue.");
                }
            }

        } catch (IOException e) {
            System.out.println("Erreur client : " + e.getMessage());

        } finally {

            // 5. Déconnexion et mise à jour du statut
            if (registered) {

                boolean removed = clientManager.removeClient(userId, this);

                if (removed) {
                    utilisateur.setStatut(StatutUtilisateur.DECONNECTE);
                    utilisateurDAO.modifier(utilisateur);

                    clientManager.broadcast(
                            "[INFO] " + username + " a quitté le serveur.",
                            null);
                }
            }

            try {
                clientSocket.close();
            } catch (IOException e) {
                System.out.println("Erreur fermeture socket.");
            }
        }
    }
}

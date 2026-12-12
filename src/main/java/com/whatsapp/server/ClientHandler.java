
package com.whatsapp.server;

import com.whatsapp.DAO.UtilisateurDAOImpl;
import com.whatsapp.DAO.ConversationDAOImpl;
import com.whatsapp.DAO.MessageDAOImpl;

import com.whatsapp.model.StatutUtilisateur;
import com.whatsapp.model.Utilisateur;
import com.whatsapp.model.Conversation;
import com.whatsapp.model.ConversationPrivee;
import com.whatsapp.model.Message;
import com.whatsapp.model.MessageNormal;

import java.util.List;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;

public class ClientHandler implements Runnable {

    private final Socket clientSocket;
    private final ClientManager clientManager;

    private final UtilisateurDAOImpl utilisateurDAO = new UtilisateurDAOImpl();
    private final ConversationDAOImpl conversationDAO = new ConversationDAOImpl();
    private final MessageDAOImpl messageDAO = new MessageDAOImpl();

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

    public synchronized boolean sendMessage(String message) {

        if (output == null || clientSocket.isClosed()) {
            return false;
        }

        output.println(message);

        if (output.checkError()) {
            System.out.println("Erreur d'envoi vers l'utilisateur ID " + userId);

            try {
                clientSocket.close();
            } catch (IOException e) {
                System.out.println("Erreur lors de la fermeture du socket : "
                        + e.getMessage());
            }

            return false;
        }

        return true;
    }

    private int trouverOuCreerConversation(int destinataireId) {

        var conversations = conversationDAO.afficherParUtilisateur(userId);

        for (Conversation conversation : conversations) {

            if (conversation instanceof ConversationPrivee cp) {

                int id1 = cp.getUtilisateur1().getId();
                int id2 = cp.getUtilisateur2().getId();

                if ((id1 == userId && id2 == destinataireId)
                        || (id1 == destinataireId && id2 == userId)) {
                    return cp.getId();
                }
            }
        }

        Utilisateur destinataire = utilisateurDAO.rechercher(destinataireId);

        if (destinataire == null) {
            return -1;
        }

        ConversationPrivee nouvelleConversation = new ConversationPrivee(
                0,
                LocalDateTime.now(),
                utilisateur,
                destinataire);

        conversationDAO.ajouter(nouvelleConversation);

        return nouvelleConversation.getId();
    }

    private int trouverConversation(int destinataireId) {

        var conversations = conversationDAO.afficherParUtilisateur(userId);

        for (Conversation conversation : conversations) {

            if (conversation instanceof ConversationPrivee cp) {

                int id1 = cp.getUtilisateur1().getId();
                int id2 = cp.getUtilisateur2().getId();

                if ((id1 == userId && id2 == destinataireId)
                        || (id1 == destinataireId && id2 == userId)) {
                    return cp.getId();
                }
            }
        }

        return -1;
    }

    @Override
    public void run() {

        try (
                BufferedReader input = new BufferedReader(
                        new InputStreamReader(clientSocket.getInputStream()));

                PrintWriter writer = new PrintWriter(
                        clientSocket.getOutputStream(), true)) {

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

            userId = utilisateur.getId();
            username = utilisateur.getNom();

            // 2. Vérifier si l'utilisateur est déjà connecté
            if (!clientManager.addClient(userId, this)) {
                sendMessage("ERREUR : Utilisateur déjà connecté.");
                return;
            }

            registered = true;

            // 3. Mettre à jour le statut
            utilisateur.setStatut(StatutUtilisateur.CONNECTE);
            utilisateurDAO.modifier(utilisateur);

            sendMessage("Bienvenue " + username + " !");

            clientManager.broadcast(
                    "[INFO] " + username + " a rejoint le serveur.",
                    this);

            // 4. Traiter les commandes
            String message;

            while ((message = input.readLine()) != null) {

                // Utilisateurs connectés
                if (message.equalsIgnoreCase("/users")) {

                    var users = clientManager.getConnectedUsernames();
                    sendMessage("Utilisateurs connectés : " + users);

                }

                // Envoyer un message privé
                else if (message.startsWith("/msg ")) {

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

                    if (recipientId == userId) {
                        sendMessage("ERREUR : Vous ne pouvez pas vous envoyer un message.");
                        continue;
                    }

                    String content = parts[2];

                    // Trouver ou créer la conversation
                    int conversationId = trouverOuCreerConversation(recipientId);

                    if (conversationId == -1) {
                        sendMessage("ERREUR : Destinataire introuvable.");
                        continue;
                    }

                    // Construire le message
                    MessageNormal nouveauMessage = new MessageNormal(
                            0,
                            content,
                            LocalDateTime.now(),
                            utilisateur);

                    // Enregistrer le message
                    boolean saved = messageDAO.ajouter(
                            nouveauMessage,
                            conversationId);

                    if (!saved) {
                        sendMessage("ERREUR : Impossible d'enregistrer le message.");
                        continue;
                    }

                    // Transmettre si le destinataire est connecté
                    ClientHandler target = clientManager.getClient(recipientId);

                    if (target != null) {

                        target.sendMessage(
                                "[Message de " + username + "] " + content);

                        sendMessage("Message envoyé à l'utilisateur ID " + recipientId);

                    } else {
                        sendMessage("Message enregistré. Le destinataire est déconnecté.");
                    }

                }

                // Afficher les messages non lus
                else if (message.equalsIgnoreCase("/unread")) {

                    List<Message> messagesNonLus = messageDAO.afficherMessagesNonLus(userId);

                    if (messagesNonLus.isEmpty()) {
                        sendMessage("Vous n'avez aucun message non lu.");
                        continue;
                    }

                    sendMessage("===== MESSAGES NON LUS =====");

                    DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

                    for (Message m : messagesNonLus) {

                        String date = m.getDateEnvoi().format(formatter);

                        sendMessage(
                                "[" + date + "] "
                                        + m.getExpediteur().getNom()
                                        + " : " + m.getContenu());
                    }

                    sendMessage("===== FIN DES MESSAGES NON LUS =====");

                }

                // Afficher l'historique d'une conversation
                else if (message.startsWith("/history ")) {

                    String[] parts = message.split(" ", 2);

                    if (parts.length < 2 || parts[1].isBlank()) {
                        sendMessage("UTILISATION : /history ID");
                        continue;
                    }

                    int recipientId;

                    try {
                        recipientId = Integer.parseInt(parts[1].trim());
                    } catch (NumberFormatException e) {
                        sendMessage("ERREUR : L'ID doit être un nombre.");
                        continue;
                    }

                    // Rechercher la conversation privée
                    int conversationId = trouverConversation(recipientId);

                    if (conversationId == -1) {
                        sendMessage("Aucune conversation trouvée.");
                        continue;
                    }

                    // Récupérer les messages
                    List<Message> historique = messageDAO.afficherParConversation(conversationId);

                    if (historique.isEmpty()) {
                        sendMessage("Aucun message dans cette conversation.");
                        continue;
                    }

                    DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

                    sendMessage("===== HISTORIQUE =====");

                    for (Message m : historique) {

                        String date = m.getDateEnvoi().format(formatter);

                        sendMessage(
                                "[" + date + "] "
                                        + m.getExpediteur().getNom()
                                        + " : " + m.getContenu());
                    }

                    // Marquer les messages reçus comme lus
                    messageDAO.marquerCommeLus(conversationId, userId);

                    sendMessage("===== FIN HISTORIQUE =====");

                }

                // Déconnexion
                else if (message.equalsIgnoreCase("exit")) {
                    break;
                }

                else {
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

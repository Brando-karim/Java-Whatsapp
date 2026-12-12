
package com.whatsapp.server;

import com.whatsapp.DAO.UtilisateurDAOImpl;
import com.whatsapp.model.StatutUtilisateur;
import com.whatsapp.model.Utilisateur;
import com.whatsapp.DAO.ConversationDAOImpl;
import com.whatsapp.DAO.MessageDAOImpl;
import com.whatsapp.model.Conversation;
import com.whatsapp.model.ConversationPrivee;
import com.whatsapp.model.MessageNormal;
import com.whatsapp.model.Message;
import java.util.List;
import java.time.format.DateTimeFormatter;

import java.time.LocalDateTime;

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

    public synchronized void sendMessage(String message) {
        if (output != null) {
            output.println(message);
        }
    }

    private int trouverOuCreerConversation(int destinataireId) {

        // 1. Chercher une conversation existante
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

        // 2. Si aucune conversation n'existe, récupérer le destinataire
        Utilisateur destinataire = utilisateurDAO.rechercher(destinataireId);

        if (destinataire == null) {
            return -1;
        }

        // 3. Créer une nouvelle conversation privée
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

                    if (recipientId == userId) {
                        sendMessage("ERREUR : Vous ne pouvez pas vous envoyer un message.");
                        continue;
                    }

                    String content = parts[2];

                    // 1. Trouver ou créer la conversation
                    int conversationId = trouverOuCreerConversation(recipientId);

                    if (conversationId == -1) {
                        sendMessage("ERREUR : Destinataire introuvable.");
                        continue;
                    }

                    // 2. Construire le message
                    MessageNormal nouveauMessage = new MessageNormal(
                            0,
                            content,
                            LocalDateTime.now(),
                            utilisateur);

                    // 3. Enregistrer le message
                    boolean saved = messageDAO.ajouter(nouveauMessage, conversationId);

                    if (!saved) {
                        sendMessage("ERREUR : Impossible d'enregistrer le message.");
                        continue;
                    }

                    // 4. Transmettre si le destinataire est connecté
                    ClientHandler target = clientManager.getClient(recipientId);

                    if (target != null) {
                        target.sendMessage(
                                "[Message de " + username + "] " + content);

                        sendMessage("Message envoyé à l'utilisateur ID " + recipientId);
                    } else {
                        sendMessage("Message enregistré. Le destinataire est déconnecté.");
                    }
                } else if (message.startsWith("/history ")) {

                    String[] parts = message.split(" ", 2);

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

                    sendMessage("===== FIN HISTORIQUE =====");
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

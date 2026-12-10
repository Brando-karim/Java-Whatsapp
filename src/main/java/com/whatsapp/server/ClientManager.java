
package com.whatsapp.server;

import java.util.concurrent.ConcurrentHashMap;

public class ClientManager {

    // Stocke les utilisateurs connectés et leur gestionnaire de connexion.
    // Clé : nom de l'utilisateur.
    // Valeur : son ClientHandler.
    private final ConcurrentHashMap<String, ClientHandler> clients =
            new ConcurrentHashMap<>();

    // Ajouter un utilisateur à la liste des clients connectés.
    public void addClient(String username, ClientHandler handler) {
        clients.put(username, handler);

        System.out.println(username + " est maintenant connecté.");
        System.out.println("Nombre d'utilisateurs connectés : "
        + getConnectedClientsCount());
    }

    // Retirer un utilisateur de la liste.
    public void removeClient(String username) {
        clients.remove(username);

        System.out.println(username + " s'est déconnecté.");
    }

    // Vérifier si un utilisateur est connecté.
    public boolean isConnected(String username) {
        return clients.containsKey(username);
    }

    // Retourner le nombre d'utilisateurs connectés.
    public int getConnectedClientsCount() {
        return clients.size();
    }
}

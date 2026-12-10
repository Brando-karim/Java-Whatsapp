
package com.whatsapp.server;

import java.util.concurrent.ConcurrentHashMap;
import java.util.ArrayList;
import java.util.List;

public class ClientManager {

    private final ConcurrentHashMap<String, ClientHandler> clients = new ConcurrentHashMap<>();

    // Ajouter un utilisateur seulement si son username est disponible.
    public boolean addClient(String username, ClientHandler handler) {

        ClientHandler existing = clients.putIfAbsent(username, handler);

        if (existing != null) {
            return false;
        }

        System.out.println(username + " est maintenant connecté.");
        System.out.println("Nombre d'utilisateurs connectés : "
                + getConnectedClientsCount());

        return true;
    }

    // Supprimer uniquement la connexion correspondante.
    public void removeClient(String username, ClientHandler handler) {

        if (clients.remove(username, handler)) {
            System.out.println(username + " s'est déconnecté.");
            System.out.println("Nombre d'utilisateurs connectés : "
                    + getConnectedClientsCount());
        }
    }

    // Retrouver la connexion d'un utilisateur.
    public ClientHandler getClient(String username) {
        return clients.get(username);
    }

    // Vérifier si un utilisateur est connecté.
    public boolean isConnected(String username) {
        return clients.containsKey(username);
    }

    // Nombre d'utilisateurs connectés.
    public int getConnectedClientsCount() {
        return clients.size();
    }

    // Retourner une copie de la liste des utilisateurs connectés.
    public List<String> getConnectedUsernames() {
        return new ArrayList<>(clients.keySet());
    }

    // Diffuser une notification à tous les utilisateurs connectés.
    public void broadcast(String message, ClientHandler excludedClient) {

        for (ClientHandler client : clients.values()) {

            if (client != excludedClient) {
                client.sendMessage(message);
            }
        }
    }
}

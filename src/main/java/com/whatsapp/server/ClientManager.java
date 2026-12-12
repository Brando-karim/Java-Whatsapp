
package com.whatsapp.server;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

public class ClientManager {

    private final ConcurrentHashMap<Integer, ClientHandler> clients = new ConcurrentHashMap<>();

    // Ajouter un utilisateur avec son ID SQLite.
    public boolean addClient(int userId, ClientHandler handler) {

        ClientHandler existing = clients.putIfAbsent(userId, handler);

        if (existing != null) {
            return false;
        }

        System.out.println("Utilisateur ID " + userId + " connecté.");
        System.out.println("Nombre d'utilisateurs connectés : "
                + getConnectedClientsCount());

        return true;
    }

    // Supprimer un utilisateur.
    public boolean removeClient(int userId, ClientHandler handler) {

        boolean removed = clients.remove(userId, handler);

        if (removed) {
            System.out.println("Utilisateur ID " + userId + " déconnecté.");
            System.out.println("Nombre d'utilisateurs connectés : "
                    + getConnectedClientsCount());
        }

        return removed;
    }

    // Récupérer un client par son ID.
    public ClientHandler getClient(int userId) {
        return clients.get(userId);
    }

    public boolean isConnected(int userId) {
        return clients.containsKey(userId);
    }

    public int getConnectedClientsCount() {
        return clients.size();
    }

    // Récupérer les noms des utilisateurs connectés.

    public List<String> getConnectedUsernames() {
        List<String> users = new ArrayList<>();

        for (var entry : clients.entrySet()) {
            users.add("ID: " + entry.getKey()
                    + " - " + entry.getValue().getUsername());
        }

        return users;
    }

    // Diffuser un message à tous les clients sauf celui qui est exclu.
    public void broadcast(String message, ClientHandler excludedClient) {

        for (ClientHandler client : clients.values()) {

            if (client != excludedClient) {
                client.sendMessage(message);
            }
        }
    }
}

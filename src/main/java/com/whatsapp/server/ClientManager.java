
package com.whatsapp.server;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

public class ClientManager {

    private final ConcurrentHashMap<String, ClientHandler> clients = new ConcurrentHashMap<>();

    // Ajouter un utilisateur.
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

    // Supprimer un utilisateur.
    public boolean removeClient(String username, ClientHandler handler) {

        boolean removed = clients.remove(username, handler);

        if (removed) {
            System.out.println(username + " s'est déconnecté.");
            System.out.println("Nombre d'utilisateurs connectés : "
                    + getConnectedClientsCount());
        }

        return removed;
    }

    public ClientHandler getClient(String username) {
        return clients.get(username);
    }

    public boolean isConnected(String username) {
        return clients.containsKey(username);
    }

    public int getConnectedClientsCount() {
        return clients.size();
    }

    // Récupérer les noms des utilisateurs connectés.
    public List<String> getConnectedUsernames() {
        return new ArrayList<>(clients.keySet());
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

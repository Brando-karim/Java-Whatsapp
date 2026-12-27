
package com.whatsapp.server;

import com.whatsapp.protocol.PresenceProtocol;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public class ClientManager {

    private final ConcurrentHashMap<Integer, ClientHandler> clients = new ConcurrentHashMap<>();
    private final ConcurrentMap<Integer, Object> userLifecycleLocks = new ConcurrentHashMap<>();

    // Ajouter un utilisateur avec son ID SQLite.
    public boolean addClient(int userId, ClientHandler handler) {
        return addClient(userId, handler, () -> {
        });
    }

    public boolean addClient(int userId, ClientHandler handler, Runnable afterRegistered) {
        synchronized (userLifecycleLock(userId)) {
            ClientHandler existing = clients.putIfAbsent(userId, handler);

            if (existing != null) {
                return false;
            }

            try {
                afterRegistered.run();
            } catch (RuntimeException | Error failure) {
                clients.remove(userId, handler);
                throw failure;
            }

            System.out.println("Utilisateur ID " + userId + " connecté.");
            System.out.println("Nombre d'utilisateurs connectés : "
                    + getConnectedClientsCount());

            return true;
        }
    }

    // Supprimer un utilisateur.
    public boolean removeClient(int userId, ClientHandler handler) {
        return removeClient(userId, handler, () -> {
        });
    }

    public boolean removeClient(int userId, ClientHandler handler, Runnable afterRemoved) {
        synchronized (userLifecycleLock(userId)) {
            boolean removed = clients.remove(userId, handler);

            if (removed) {
                afterRemoved.run();
                System.out.println("Utilisateur ID " + userId + " déconnecté.");
                System.out.println("Nombre d'utilisateurs connectés : "
                        + getConnectedClientsCount());
            }

            return removed;
        }
    }

    private Object userLifecycleLock(int userId) {
        return userLifecycleLocks.computeIfAbsent(userId, ignored -> new Object());
    }

    // Récupérer un client par son ID.
    public ClientHandler getClient(int userId) {
        return clients.get(userId);
    }

    public boolean isConnected(int userId) {
        return clients.containsKey(userId);
    }

    public void publishPresence(int userId, ClientHandler session, boolean online) {
        synchronized (userLifecycleLock(userId)) {
            if (online ? clients.get(userId) != session : clients.containsKey(userId)) {
                return;
            }
            String event = PresenceProtocol.encode(userId, online);
            for (ClientHandler client : clients.values()) {
                if (client != session) {
                    client.sendPresence(event);
                }
            }
        }
    }

    void publishAvatar(int ownerId) {
        for (ClientHandler client : clients.values()) {
            client.refreshAvatar(ownerId, false);
        }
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

    public void broadcastToReadyClients(String message, ClientHandler excludedClient) {
        for (ClientHandler client : clients.values()) {
            if (client != excludedClient) {
                client.sendToReadyClient(message);
            }
        }
    }
}

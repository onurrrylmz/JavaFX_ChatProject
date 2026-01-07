//@Onur Yılmaz
//@Muhammed Vonal

package chatproject;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

public class ServerApp extends Application {

    private TextArea serverLog;
    private static final ConcurrentHashMap<String, ClientHandler> clients = new ConcurrentHashMap<>();
    private static final Lock clientLock = new ReentrantLock();
    private ExecutorService executorService;
    private ServerSocket serverSocket;

    @Override
    public void start(Stage primaryStage) {
        TextInputDialog dialog = new TextInputDialog("12000");
        dialog.setTitle("Server Configuration");
        dialog.setHeaderText("Enter port address of the server");
        dialog.setContentText("Port:");

        Optional<String> result = dialog.showAndWait();
        if (result.isPresent()) {
            try {
                int port = Integer.parseInt(result.get());
                
                serverLog = new TextArea();
                serverLog.setEditable(false);
                StackPane root = new StackPane(serverLog);
                Scene scene = new Scene(root, 500, 300);
                
                primaryStage.setTitle("Server Log");
                primaryStage.setScene(scene);
                primaryStage.show();
                
                executorService = Executors.newCachedThreadPool();
                
                new Thread(() -> runServer(port)).start();
                
                primaryStage.setOnCloseRequest(e -> {
                    shutdownServer();
                });
                
            } catch (NumberFormatException e) {
                System.out.println("Invalid Port");
            }
        }
    }

    private void runServer(int port) {
        try {
            serverSocket = new ServerSocket(port);
            InetAddress inetAddress = InetAddress.getLocalHost();
            Platform.runLater(() -> {
                serverLog.appendText("Server started at " + new Date() + "\n");
                serverLog.appendText("Host: " + inetAddress.getHostName() + "\n");
                serverLog.appendText("IP Address: " + inetAddress.getHostAddress() + "\n");
                serverLog.appendText("Port: " + port + "\n\n");
            });
            
            while (!serverSocket.isClosed()) {
                try {
                    Socket socket = serverSocket.accept();
                    InetAddress clientAddress = socket.getInetAddress();
                    Platform.runLater(() -> 
                        serverLog.appendText("Connection request from: " + 
                            clientAddress.getHostAddress() + "\n"));
                    
                    ClientHandler task = new ClientHandler(socket);
                    executorService.execute(task);
                } catch (IOException ex) {
                    if (!serverSocket.isClosed()) {
                        Platform.runLater(() -> 
                            serverLog.appendText("Error accepting client: " + ex.getMessage() + "\n"));
                    }
                }
            }
        } catch (IOException ex) {
            Platform.runLater(() -> serverLog.appendText("Server error: " + ex.toString() + "\n"));
        }
    }

    private void shutdownServer() {
        try {
            if (serverSocket != null && !serverSocket.isClosed()) {
                serverSocket.close();
            }
            if (executorService != null) {
                executorService.shutdown();
            }
            clients.values().forEach(ClientHandler::closeConnection);
        } catch (IOException ex) {
            System.err.println("Error during shutdown: " + ex.getMessage());
        }
    }

    class ClientHandler implements Runnable {
        private Socket socket;
        private DataInputStream inputFromClient;
        private DataOutputStream outputToClient;
        private String username;
        private volatile boolean running = true;

        public ClientHandler(Socket socket) {
            this.socket = socket;
        }

        @Override
        public void run() {
            try {
                inputFromClient = new DataInputStream(socket.getInputStream());
                outputToClient = new DataOutputStream(socket.getOutputStream());

                username = inputFromClient.readUTF();
                
                if (!isValidUsername(username)) {
                    outputToClient.writeUTF("CMD_ERROR");
                    outputToClient.writeUTF("Invalid or taken username. Must be 3-20 alphanumeric characters.");
                    outputToClient.flush();
                    return;
                }
                
                clientLock.lock();
                try {
                    clients.put(username, this);
                } finally {
                    clientLock.unlock();
                }
                
                Platform.runLater(() -> 
                    serverLog.appendText("Client connected: " + username + 
                        " from " + socket.getInetAddress().getHostAddress() + 
                        " at " + new Date() + "\n"));
                
                outputToClient.writeUTF("CMD_CONNECTED");
                outputToClient.writeUTF("Welcome to the chat, " + username + "!");
                outputToClient.flush();
                
                broadcastClientList();

                while (running) {
                    String target = inputFromClient.readUTF();
                    String message = inputFromClient.readUTF();

                    if (message.trim().isEmpty()) {
                        continue;
                    }

                    if (target.equals("General")) {
                        broadcastMessage("General", username + ": " + message);
                    } else {
                        sendPrivateMessage(target, message);
                    }
                }
            } catch (IOException e) {
                if (running) {
                    Platform.runLater(() -> 
                        serverLog.appendText("Connection lost: " + username + " - " + e.getMessage() + "\n"));
                }
            } finally {
                closeConnection();
                if (username != null) {
                    clientLock.lock();
                    try {
                        clients.remove(username);
                    } finally {
                        clientLock.unlock();
                    }
                    broadcastClientList();
                    Platform.runLater(() -> 
                        serverLog.appendText("Client disconnected: " + username + " at " + new Date() + "\n"));
                }
            }
        }

        private boolean isValidUsername(String name) {
            return name != null && 
                   name.length() >= 3 && 
                   name.length() <= 20 && 
                   name.matches("[a-zA-Z0-9_]+") &&
                   !clients.containsKey(name);
        }

        private void broadcastClientList() {
            clientLock.lock();
            try {
                List<String> activeUsers = new ArrayList<>(clients.keySet());
                String listMsg = String.join(",", activeUsers);
                
                clients.values().forEach(client -> {
                    try {
                        synchronized (client.outputToClient) {
                            client.outputToClient.writeUTF("CMD_UPDATE_USERS");
                            client.outputToClient.writeUTF(listMsg);
                            client.outputToClient.flush();
                        }
                    } catch (IOException e) {
                        System.err.println("Error updating user list for: " + client.username);
                    }
                });
            } finally {
                clientLock.unlock();
            }
        }

        private void broadcastMessage(String channel, String msg) {
            clientLock.lock();
            try {
                clients.values().forEach(client -> {
                    try {
                        String displayMsg = client.username.equals(this.username) 
                            ? "You: " + msg.substring(msg.indexOf(": ") + 2)
                            : msg;
                        
                        synchronized (client.outputToClient) {
                            client.outputToClient.writeUTF("CMD_MSG");
                            client.outputToClient.writeUTF(channel);
                            client.outputToClient.writeUTF(displayMsg);
                            client.outputToClient.flush();
                        }
                    } catch (IOException e) {
                        System.err.println("Error broadcasting to: " + client.username);
                    } catch (StringIndexOutOfBoundsException e) {
                        System.err.println("Invalid message format");
                    }
                });
            } finally {
                clientLock.unlock();
            }
        }

        private void sendPrivateMessage(String targetUser, String msg) {
            clientLock.lock();
            try {
                ClientHandler targetClient = clients.get(targetUser);
                
                if (targetClient != null) {
                    try {
                        synchronized (targetClient.outputToClient) {
                            targetClient.outputToClient.writeUTF("CMD_MSG");
                            targetClient.outputToClient.writeUTF(username);
                            targetClient.outputToClient.writeUTF(username + " (whisper): " + msg);
                            targetClient.outputToClient.flush();
                        }
                    } catch (IOException e) {
                        System.err.println("Error sending private message to: " + targetUser);
                    }
                }
                
                try {
                    synchronized (this.outputToClient) {
                        this.outputToClient.writeUTF("CMD_MSG");
                        this.outputToClient.writeUTF(targetUser);
                        this.outputToClient.writeUTF("You to " + targetUser + ": " + msg);
                        this.outputToClient.flush();
                    }
                } catch (IOException e) {
                    System.err.println("Error sending confirmation to sender");
                }
            } finally {
                clientLock.unlock();
            }
        }

        public void closeConnection() {
            running = false;
            try {
                if (socket != null && !socket.isClosed()) {
                    socket.close();
                }
            } catch (IOException e) {
                System.err.println("Error closing socket: " + e.getMessage());
            }
        }
    }

    @Override
    public void stop() throws Exception {
        shutdownServer();
        super.stop();
        System.exit(0);
    }

    public static void main(String[] args) {
        launch(args);
    }
}
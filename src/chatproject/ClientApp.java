//@Onur Yılmaz
//@Muhammed Vonal

package chatproject;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.net.UnknownHostException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ClientApp extends Application {

    private DataInputStream fromServer;
    private DataOutputStream toServer;
    private Socket socket;
    private ExecutorService executorService;
    
    private TextArea messageArea;
    private TextField inputField;
    private ListView<String> clientList;
    private Button sendButton;
    private Label statusLabel;
    
    private String username;
    
    private final Map<String, StringBuilder> chatHistory = new HashMap<>();
    
    private String currentChatPartner = "General";
    
    private volatile boolean isUpdatingList = false;
    
    private volatile boolean connected = false;
    private volatile boolean running = true;

    @Override
    public void start(Stage primaryStage) {
        executorService = Executors.newCachedThreadPool();
        
        String serverAddress = "localhost";
        int serverPort = 12000;

        TextInputDialog ipDialog = new TextInputDialog("localhost");
        ipDialog.setTitle("IP Address");
        ipDialog.setHeaderText("Enter IP Address of host");
        ipDialog.setContentText("IP:");
        Optional<String> ipResult = ipDialog.showAndWait();
        if (ipResult.isPresent()) {
            serverAddress = ipResult.get().trim();
        } else {
            Platform.exit();
            return;
        }

        TextInputDialog portDialog = new TextInputDialog("12000");
        portDialog.setTitle("Port");
        portDialog.setHeaderText("Enter port address");
        portDialog.setContentText("Port:");
        Optional<String> portResult = portDialog.showAndWait();
        if (portResult.isPresent()) {
            try {
                serverPort = Integer.parseInt(portResult.get().trim());
                if (serverPort < 1024 || serverPort > 65535) {
                    showError("Port must be between 1024 and 65535");
                    Platform.exit();
                    return;
                }
            } catch (NumberFormatException e) {
                showError("Invalid port number");
                Platform.exit();
                return;
            }
        } else {
            Platform.exit();
            return;
        }

        TextInputDialog nameDialog = new TextInputDialog("");
        nameDialog.setTitle("Username");
        nameDialog.setHeaderText("Please enter your name");
        nameDialog.setContentText("Username (3-20 alphanumeric):");
        Optional<String> nameResult = nameDialog.showAndWait();
        if (nameResult.isPresent() && !nameResult.get().trim().isEmpty()) {
            username = nameResult.get().trim();
            if (!isValidUsername(username)) {
                showError("Username must be 3-20 alphanumeric characters");
                Platform.exit();
                return;
            }
        } else {
            Platform.exit();
            return;
        }

        chatHistory.put("General", new StringBuilder());

        BorderPane mainPane = new BorderPane();
        mainPane.setPadding(new Insets(10));
        mainPane.setStyle("-fx-border-color: green; -fx-border-width: 2;");

        statusLabel = new Label("Status: Connecting...");
        statusLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: orange;");
        BorderPane topPane = new BorderPane();
        topPane.setPadding(new Insets(5));
        topPane.setLeft(statusLabel);
        mainPane.setTop(topPane);

        messageArea = new TextArea();
        messageArea.setEditable(false);
        messageArea.setWrapText(true);
        ScrollPane scrollPane = new ScrollPane(messageArea);
        scrollPane.setFitToWidth(true);
        scrollPane.setFitToHeight(true);
        mainPane.setCenter(scrollPane);

        VBox rightPane = new VBox(5);
        rightPane.setPadding(new Insets(5));
        rightPane.setStyle("-fx-border-color: green;");
        
        Label connectedLabel = new Label("Connected Clients");
        connectedLabel.setStyle("-fx-font-weight: bold;");
        rightPane.getChildren().add(connectedLabel);
        
        clientList = new ListView<>();
        clientList.getItems().add("General");
        clientList.setPrefWidth(150);
        
        clientList.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (!isUpdatingList && newVal != null && !newVal.equals(currentChatPartner)) {
                currentChatPartner = newVal;
                refreshScreen();
            }
        });
        
        rightPane.getChildren().add(clientList);
        VBox.setVgrow(clientList, Priority.ALWAYS);
        mainPane.setRight(rightPane);
        BorderPane.setMargin(rightPane, new Insets(0, 0, 0, 10));

        BorderPane bottomPane = new BorderPane();
        bottomPane.setPadding(new Insets(5));
        bottomPane.setStyle("-fx-border-color: green;");
        
        Label promptLabel = new Label("Enter message: ");
        bottomPane.setLeft(promptLabel);
        
        inputField = new TextField();
        inputField.setAlignment(Pos.CENTER_LEFT);
        inputField.setPromptText("Type your message here...");
        inputField.setOnAction(e -> sendMessage());
        inputField.setDisable(true);
        
        sendButton = new Button("Send");
        sendButton.setOnAction(e -> sendMessage());
        sendButton.setDisable(true);
        sendButton.setPrefWidth(80);
        
        HBox inputBox = new HBox(10);
        inputBox.getChildren().addAll(inputField, sendButton);
        HBox.setHgrow(inputField, Priority.ALWAYS);
        bottomPane.setCenter(inputBox);
        
        mainPane.setBottom(bottomPane);
        BorderPane.setMargin(bottomPane, new Insets(10, 0, 0, 0));

        Scene scene = new Scene(mainPane, 650, 450);
        primaryStage.setTitle("Chat Client - " + username);
        primaryStage.setScene(scene);
        primaryStage.show();
        
        clientList.getSelectionModel().select("General");
        currentChatPartner = "General";

        primaryStage.setOnCloseRequest(e -> {
            shutdown();
        });

        connectToServer(serverAddress, serverPort);
    }

    private boolean isValidUsername(String name) {
        return name != null && 
               name.length() >= 3 && 
               name.length() <= 20 && 
               name.matches("[a-zA-Z0-9_]+");
    }

    private void refreshScreen() {
        Platform.runLater(() -> {
            messageArea.clear();
            
            StringBuilder history = chatHistory.get(currentChatPartner);
            
            if (history != null) {
                messageArea.setText(history.toString());
                messageArea.positionCaret(messageArea.getText().length());
            }
        });
    }

    private void saveMessage(String category, String message) {
        chatHistory.putIfAbsent(category, new StringBuilder());
        chatHistory.get(category).append(message).append("\n");
        
        if (currentChatPartner.equals(category)) {
            Platform.runLater(() -> {
                messageArea.appendText(message + "\n");
                messageArea.positionCaret(messageArea.getText().length());
            });
        }
    }

    private void connectToServer(String host, int port) {
        executorService.execute(() -> {
            try {
                try {
                    InetAddress serverAddr = InetAddress.getByName(host);
                    Platform.runLater(() -> 
                        messageArea.appendText("Connecting to: " + serverAddr.getHostAddress() + "\n"));
                } catch (UnknownHostException e) {
                    Platform.runLater(() -> 
                        messageArea.appendText("Resolving host: " + host + "\n"));
                }

                socket = new Socket(host, port);
                fromServer = new DataInputStream(socket.getInputStream());
                toServer = new DataOutputStream(socket.getOutputStream());

                toServer.writeUTF(username);
                toServer.flush();

                Platform.runLater(() -> {
                    messageArea.appendText("Connected to server successfully!\n");
                    messageArea.appendText("You are logged in as: " + username + "\n\n");
                    statusLabel.setText("Status: Connected");
                    statusLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: green;");
                });

                connected = true;
                
                Platform.runLater(() -> {
                    inputField.setDisable(false);
                    sendButton.setDisable(false);
                });

                while (running && connected && !socket.isClosed()) {
                    try {
                        String command = fromServer.readUTF();
                        handleServerCommand(command);
                    } catch (IOException ex) {
                        if (running && connected) {
                            Platform.runLater(() -> {
                                messageArea.appendText("\n[Connection lost to server]\n");
                                statusLabel.setText("Status: Disconnected");
                                statusLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: red;");
                            });
                            connected = false;
                        }
                        break;
                    }
                }
            } catch (IOException ex) {
                Platform.runLater(() -> {
                    messageArea.appendText("Could not connect to server.\n");
                    messageArea.appendText("Error: " + ex.getMessage() + "\n");
                    statusLabel.setText("Status: Connection Failed");
                    statusLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: red;");
                    showError("Connection failed: " + ex.getMessage());
                });
            } finally {
                connected = false;
                Platform.runLater(() -> {
                    inputField.setDisable(true);
                    sendButton.setDisable(true);
                });
            }
        });
    }

    private void handleServerCommand(String command) throws IOException {
        switch (command) {
            case "CMD_UPDATE_USERS":
                String allUsers = fromServer.readUTF();
                updateUserList(allUsers);
                break;
                
            case "CMD_MSG":
                String channelOrUser = fromServer.readUTF(); 
                String msgText = fromServer.readUTF();
                saveMessage(channelOrUser, msgText);
                break;
                
            case "CMD_CONNECTED":
                String welcomeMsg = fromServer.readUTF();
                Platform.runLater(() -> 
                    messageArea.appendText(welcomeMsg + "\n\n"));
                break;
                
            case "CMD_ERROR":
                String errorMsg = fromServer.readUTF();
                Platform.runLater(() -> {
                    messageArea.appendText("[ERROR] " + errorMsg + "\n");
                    showError(errorMsg);
                    shutdown();
                });
                running = false;
                break;
                
            default:
                Platform.runLater(() -> 
                    messageArea.appendText("[Unknown command: " + command + "]\n"));
                break;
        }
    }

    private void updateUserList(String allUsers) {
        if (allUsers == null || allUsers.trim().isEmpty()) {
            return;
        }
        
        String[] users = allUsers.split(",");
        
        Platform.runLater(() -> {
            isUpdatingList = true;
            
            String previousSelection = currentChatPartner;
            
            clientList.getSelectionModel().clearSelection();
            clientList.getItems().clear();
            clientList.getItems().add("General");
            
            for (String u : users) {
                if (u != null && !u.trim().isEmpty() && !u.equals(username)) {
                    clientList.getItems().add(u);
                }
            }
            
            Platform.runLater(() -> {
                if (clientList.getItems().contains(previousSelection)) {
                    clientList.getSelectionModel().select(previousSelection);
                } else {
                    clientList.getSelectionModel().select("General");
                    currentChatPartner = "General";
                    refreshScreen();
                }
                isUpdatingList = false;
            });
        });
    }

    private void sendMessage() {
        if (!connected) {
            messageArea.appendText("[Not connected to server]\n");
            return;
        }
        
        String msg = inputField.getText().trim();
        if (msg.isEmpty()) {
            return;
        }

        executorService.execute(() -> {
            try {
                String recipient = currentChatPartner;
                if (recipient == null || recipient.isEmpty()) {
                    recipient = "General";
                }

                synchronized (toServer) {
                    toServer.writeUTF(recipient);
                    toServer.writeUTF(msg);
                    toServer.flush();
                }

                Platform.runLater(() -> inputField.clear());
                
            } catch (IOException ex) {
                Platform.runLater(() -> {
                    messageArea.appendText("[Error sending message: " + ex.getMessage() + "]\n");
                    statusLabel.setText("Status: Connection Error");
                    statusLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: red;");
                });
                connected = false;
            }
        });
    }

    private void shutdown() {
        running = false;
        connected = false;
        
        try {
            if (socket != null && !socket.isClosed()) {
                socket.close();
            }
        } catch (IOException e) {
            System.err.println("Error closing socket: " + e.getMessage());
        }
        
        if (executorService != null && !executorService.isShutdown()) {
            executorService.shutdown();
        }
    }

    private void showError(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("Error");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }
    
    @Override
    public void stop() throws Exception {
        shutdown();
        super.stop();
        System.exit(0);
    }

    public static void main(String[] args) {
        launch(args);
    }
}

package client.model;

public class User {

    private String username;
    private String avatarPath;
    private boolean online;

    public User(String username, String avatarPath) {
        this.username = username;
        this.avatarPath = avatarPath;
        this.online = true;
    }

    public String getUsername() {
        return username;
    }

    public String getAvatarPath() {
        return avatarPath;
    }

    public boolean isOnline() {
        return online;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public void setAvatarPath(String avatarPath) {
        this.avatarPath = avatarPath;
    }

    public void setOnline(boolean online) {
        this.online = online;
    }
}

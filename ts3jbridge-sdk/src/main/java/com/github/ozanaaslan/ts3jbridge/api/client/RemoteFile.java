package com.github.ozanaaslan.ts3jbridge.api.client;

import java.nio.file.Path;
import java.time.Instant;

/**
 * A file or folder in a channel, from {@link Channel#files}.
 *
 * @param folder where it is, e.g. {@code /} or {@code /pictures/}
 * @param size   in bytes
 */
public record RemoteFile(Channel channel, String folder, String name, long size, Instant changed, boolean isFolder) {

    /** The full path in the channel, e.g. {@code /pictures/cat.png}. */
    public String path() {
        return folder + name;
    }

    /** Downloads the file into a folder on this computer, replacing one with the same name. Done when it is complete. */
    public Action<Void> download(Path localFolder) {
        Server server = channel.server();
        return server.requests().transfer(server, "download " + name, code -> server.sdk().requestFile(server.id(), channel.id(), "", path(), 1, 0,
                localFolder.toAbsolutePath().toString(), code));
    }

    public Action<Void> delete() {
        Server server = channel.server();
        return server.requests().run(server, "delete " + name, code -> server.sdk().requestDeleteFile(server.id(), channel.id(), "", new String[] {path()}, code));
    }

    /** Gives it another name in the same folder. */
    public Action<Void> rename(String newName) {
        Server server = channel.server();
        return server.requests().run(server, "rename " + name, code -> server.sdk().requestRenameFile(server.id(), channel.id(), "", channel.id(), "",
                path(), folder + newName, code));
    }

    /** With a slash at both ends. */
    static String folder(String path) {
        String p = path == null ? "" : path.strip().replaceAll("^/+|/+$", "");
        return p.isEmpty() ? "/" : "/" + p + "/";
    }

    /** How the SDK wants folders: no slash at the end, except for the top. */
    static String sdkPath(String folder) {
        return folder.length() == 1 ? folder : folder.substring(0, folder.length() - 1);
    }
}

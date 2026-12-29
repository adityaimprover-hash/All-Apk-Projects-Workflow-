package com.adityasingh.trcompanion;

/**
 * Runs inside the Shizuku server process (uid 2000 "shell" when Shizuku was started
 * over ADB, uid 0 when it was started as root). Every call is a plain file operation
 * executed with that identity.
 */
interface IFileService {

    // Reserved transaction code used by the Shizuku server to tear the service down.
    void destroy() = 16777114;

    String identity() = 1;
    String listDirectory(String path, boolean recursive) = 2;
    String stat(String path) = 3;
    long fileLength(String path) = 4;
    byte[] readChunk(String path, long offset, int length) = 5;
    void writeChunk(String path, long offset, in byte[] data) = 6;
    boolean deletePath(String path) = 7;
    boolean copyPath(String src, String dst) = 8;
    boolean makeDirectories(String path) = 9;
    boolean pathExists(String path) = 10;
    String sha256(String path) = 11;
    boolean renamePath(String src, String dst) = 12;
    String runShell(String command) = 13;
}

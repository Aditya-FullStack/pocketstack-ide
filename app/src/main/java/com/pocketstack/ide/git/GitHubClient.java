package com.pocketstack.ide.git;

import com.pocketstack.ide.project.Project;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * Pushes a project to GitHub through the REST API (Git Data), so the app needs no git binary.
 * A personal access token with `repo` scope is used; it is stored in the app's preferences.
 */
public final class GitHubClient {

    private static final String API = "https://api.github.com";

    private GitHubClient() {
    }

    public static String push(Project project, String owner, String repo, String branch,
                              String token, String message, List<String> log)
            throws IOException {
        try {

            String repoPath = "/repos/" + owner + "/" + repo;

            JSONObject ref = new JSONObject(call("GET", API + repoPath + "/git/ref/heads/" + branch,
                    token, null));
            String parentSha = ref.getJSONObject("object").getString("sha");
            JSONObject parentCommit = new JSONObject(call("GET",
                    API + repoPath + "/git/commits/" + parentSha, token, null));
            String parentTree = parentCommit.getJSONObject("tree").getString("sha");

            List<File> files = new ArrayList<>();
            collect(project.dir, project.dir, files);
            if (files.isEmpty()) {
                throw new IOException("Nothing to push");
            }
            log.add("pushing " + files.size() + " files to " + owner + "/" + repo + "@" + branch);

            JSONArray treeEntries = new JSONArray();
            for (File file : files) {
                String path = project.dir.toURI().relativize(file.toURI()).getPath();
                String content = Base64.getEncoder().encodeToString(readAll(file));
                JSONObject blobBody = new JSONObject()
                        .put("content", content)
                        .put("encoding", "base64");
                JSONObject blob = new JSONObject(call("POST", API + repoPath + "/git/blobs", token,
                        blobBody.toString()));
                treeEntries.put(new JSONObject()
                        .put("path", path)
                        .put("mode", "100644")
                        .put("type", "blob")
                        .put("sha", blob.getString("sha")));
            }

            JSONObject treeBody = new JSONObject()
                    .put("base_tree", parentTree)
                    .put("tree", treeEntries);
            JSONObject tree = new JSONObject(call("POST", API + repoPath + "/git/trees", token,
                    treeBody.toString()));

            JSONObject commitBody = new JSONObject()
                    .put("message", message)
                    .put("tree", tree.getString("sha"))
                    .put("parents", new JSONArray().put(parentSha));
            JSONObject commit = new JSONObject(call("POST", API + repoPath + "/git/commits", token,
                    commitBody.toString()));

            JSONObject updateBody = new JSONObject()
                    .put("sha", commit.getString("sha"))
                    .put("force", false);
            call("PATCH", API + repoPath + "/git/refs/heads/" + branch, token, updateBody.toString());

            log.add("pushed commit " + commit.getString("sha").substring(0, 7));
            return commit.getString("sha");
    
        } catch (org.json.JSONException e) {
            throw new IOException("GitHub response could not be parsed: " + e.getMessage(), e);
        }
    }

    /** Downloads a repository archive (no token needed for public repositories). */
    public static InputStream downloadArchive(String owner, String repo, String branch)
            throws IOException {
        URL url = new URL("https://codeload.github.com/" + owner + "/" + repo + "/zip/refs/heads/"
                + branch);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestProperty("User-Agent", "PocketStack");
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(60000);
        if (connection.getResponseCode() != 200) {
            throw new IOException("GitHub returned " + connection.getResponseCode()
                    + " for " + owner + "/" + repo);
        }
        return connection.getInputStream();
    }

    private static void collect(File root, File dir, List<File> out) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            String name = child.getName();
            if (name.equals("node_modules") || name.equals(".pylibs") || name.equals(".git")) {
                continue;
            }
            if (child.isDirectory()) {
                collect(root, child, out);
            } else if (child.length() < 20 * 1024 * 1024) {
                out.add(child);
            }
        }
    }

    private static byte[] readAll(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }

    private static String call(String method, String url, String token, String body)
            throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setRequestMethod(method);
        connection.setRequestProperty("Authorization", "Bearer " + token);
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        connection.setRequestProperty("User-Agent", "PocketStack");
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(60000);
        if (body != null) {
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            try (OutputStream out = connection.getOutputStream()) {
                out.write(body.getBytes(StandardCharsets.UTF_8));
            }
        }
        int code = connection.getResponseCode();
        InputStream stream = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
        StringBuilder text = new StringBuilder();
        if (stream != null) {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    text.append(line);
                }
            }
        }
        if (code >= 400) {
            throw new IOException("GitHub " + code + ": " + text);
        }
        return text.toString();
    }
}

package com.onwear.mini.net;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** JSON over HTTPS with the platform's own client. Blocking. */
final class Http {

    private Http() {
    }

    /** GET if {@code form} is null, else a form POST. */
    static JSONObject json(String url, Map<String, String> form, String bearer) throws IOException, JSONException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(15_000);
            c.setReadTimeout(20_000);
            if (bearer != null) {
                c.setRequestProperty("Authorization", "Bearer " + bearer);
            }
            if (form != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                c.getOutputStream().write(encode(form).getBytes(StandardCharsets.UTF_8));
            }
            int code = c.getResponseCode();
            String body = read(code < 400 ? c.getInputStream() : c.getErrorStream());
            if (code >= 400) {
                String message = "";
                try {
                    message = new JSONObject(body).optString("message", "");
                } catch (JSONException ignored) {
                    // not every error is JSON
                }
                throw new IOException("Server answered " + code + (message.isEmpty() ? "" : ": " + message));
            }
            return new JSONObject(body);
        } finally {
            c.disconnect();
        }
    }

    static String encode(Map<String, String> values) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : values.entrySet()) {
            sb.append(sb.length() == 0 ? "" : "&").append(e.getKey()).append('=')
                    .append(URLEncoder.encode(e.getValue(), "UTF-8"));
        }
        return sb.toString();
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) {
            return "";
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return out.toString("UTF-8");
    }
}

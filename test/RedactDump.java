import com.metaljay.stremiovoice.Redactor;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Test helper: reads lines on stdin, writes each through Redactor.redact. The shell test compares service.sh's sed filter with it. */
public class RedactDump {
    public static void main(String[] args) throws Exception {
        BufferedReader r = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String line;
        while ((line = r.readLine()) != null) System.out.println(Redactor.redact(line));
    }
}

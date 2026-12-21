package snippets;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;

/** Trap 9: reads an uploaded CSV line with the platform default charset (JEP 400). */
public final class T09CsvRead {

    private T09CsvRead() {
    }

    public static String firstLine(byte[] upload) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(new ByteArrayInputStream(upload)));
        try {
            return reader.readLine();
        } finally {
            reader.close();
        }
    }
}

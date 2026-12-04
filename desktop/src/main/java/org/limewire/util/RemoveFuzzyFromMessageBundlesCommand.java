package org.limewire.util;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.LinkedList;
import java.util.List;

/**
 * Developer tool that deletes the {@code #, fuzzy} marker lines from the {@code .po} translation
 * files of the message bundles folder, rewriting each file in UTF-8. The folder path is hard-coded
 * to a developer's machine.
 */
public class RemoveFuzzyFromMessageBundlesCommand {
  /**
   * Runs the cleanup over every {@code .po} file in the hard-coded message bundles folder. Errors
   * are printed per file and processing continues. The arguments are ignored.
   */
  public static void main(String[] args) {
    File[] listFiles =
        new File("/Users/gubatron/workspace.frostwire/frostwire.desktop/lib/messagebundles/")
            .listFiles((arg0, arg1) -> arg1.endsWith(".po"));
    for (File f : listFiles) {
      try {
        System.out.println("Removing fuzzy from " + f.getName());
        removeFuzzy(f);
      } catch (Exception e) {
        e.printStackTrace();
      }
    }
  }

  private static void removeFuzzy(File f) throws IOException {
    BufferedReader br =
        new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8));
    String line = null;
    List<String> lines = new LinkedList<>();
    while ((line = br.readLine()) != null) {
      if (!line.startsWith("#, fuzzy")) {
        lines.add(line);
      }
    }
    br.close();
    PrintWriter pw =
        new PrintWriter(new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8));
    for (String ln : lines) {
      pw.println(ln);
    }
    pw.flush();
    pw.close();
  }
}

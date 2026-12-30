/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.telluride;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The progress line of yt-dlp must be read with its whole numbers, however big they get. */
class TellurideParserProgressTest {
  private static final class Recorder implements TellurideListener {
    final List<String> progress = new ArrayList<>();

    @Override
    public void onProgress(
        float completionPercentage,
        float fileSize,
        String fileSizeUnits,
        float downloadSpeed,
        String downloadSpeedUnits,
        String ETA) {
      progress.add(
          completionPercentage
              + "|"
              + fileSize
              + fileSizeUnits
              + "|"
              + downloadSpeed
              + downloadSpeedUnits
              + "|"
              + ETA);
    }

    @Override
    public void onError(String errorMessage) {}

    @Override
    public void onFinished(int exitCode) {}

    @Override
    public void onDestination(String outputFilename) {}

    @Override
    public boolean aborted() {
      return false;
    }

    @Override
    public void onMeta(String json) {}
  }

  private static String parse(String line) {
    Recorder recorder = new Recorder();
    new TellurideParser(recorder, false).parse(line);
    assertEquals(1, recorder.progress.size(), "no progress parsed from: " + line);
    return recorder.progress.get(0);
  }

  @Test
  void smallSizesStillParse() {
    assertEquals(
        "30.5|277.93MiB|507.5KiB/s|06:29",
        parse("[download]  30.5% of 277.93MiB at 507.50KiB/s ETA 06:29"));
  }

  @Test
  void sizesOfOneThousandOrMoreKeepTheirLeadingDigits() {
    assertEquals(
        "45.2|1234.56MiB|507.5KiB/s|06:29",
        parse("[download]  45.2% of 1234.56MiB at 507.50KiB/s ETA 06:29"));
    assertEquals(
        "9.9|12345.5GiB|507.5KiB/s|06:29",
        parse("[download]   9.9% of 12345.50GiB at 507.50KiB/s ETA 06:29"));
  }

  @Test
  void ratesOfOneThousandOrMoreKeepTheirLeadingDigits() {
    assertEquals(
        "45.2|277.93MiB|1234.5KiB/s|00:10",
        parse("[download]  45.2% of 277.93MiB at 1234.50KiB/s ETA 00:10"));
  }

  @Test
  void approximateSizesWithATildeStillParse() {
    assertEquals(
        "12.5|1500.25MiB|2.5MiB/s|01:02",
        parse("[download]  12.5% of ~1500.25MiB at 2.50MiB/s ETA 01:02"));
  }

  @Test
  void aTimeOfOneHourOrMoreKeepsItsSeconds() {
    assertEquals(
        "1.5|2.75GiB|800.0KiB/s|01:02:05",
        parse("[download]   1.5% of    2.75GiB at  800.00KiB/s ETA 01:02:05"));
  }

  @Test
  void aLineWithoutAnEstimateOfTheTimeStillParses() {
    assertEquals(
        "1.5|2.75GiB|800.0KiB/s|Unknown",
        parse("[download]   1.5% of    2.75GiB at  800.00KiB/s ETA Unknown"));
    assertEquals(
        "0.1|2.75GiB|1.5KiB/s|--:--:--",
        parse("[download]   0.1% of    2.75GiB at    1.50KiB/s ETA --:--:--"));
  }

  @Test
  void anUnknownSpeedIsZero() {
    assertEquals(
        "0.0|10.0MiB|0.0B/s|Unknown",
        parse("[download]   0.0% of   10.00MiB at  Unknown B/s ETA Unknown"));
  }

  @Test
  void sizesAndSpeedsInBytesParse() {
    assertEquals(
        "50.0|900.0B|512.0B/s|00:01",
        parse("[download]  50.0% of    900.00B at    512.00B/s ETA 00:01"));
  }

  @Test
  void thePositionInTheFragmentsChangesNothing() {
    assertEquals(
        "12.5|1500.25MiB|2.5MiB/s|01:02",
        parse("[download]  12.5% of ~ 1500.25MiB at    2.50MiB/s ETA 01:02 (frag 5/20)"));
  }

  @Test
  void moreThanTheEstimateArrives() {
    assertEquals(
        "1000.0|2.0MiB|2.5MiB/s|00:00",
        parse("[download] 1000.0% of ~    2.00MiB at    2.50MiB/s ETA 00:00 (frag 1/2)"));
  }

  @Test
  void withoutATotalTheSizeIsWhatArrived() {
    assertEquals(
        "-1.0|12.3MiB|1.2MiB/s|null", parse("[download]   12.30MiB at    1.20MiB/s (00:00:10)"));
    assertEquals(
        "-1.0|12.3MiB|0.0B/s|null", parse("[download]   12.30MiB at  Unknown B/s (frag 3)"));
  }

  @Test
  void theClosingLineIsNotProgress() {
    Recorder recorder = new Recorder();
    new TellurideParser(recorder, false)
        .parse("[download] 100% of   10.00MiB in 00:00:10 at 1.00MiB/s");
    assertEquals(List.of(), recorder.progress);
  }
}

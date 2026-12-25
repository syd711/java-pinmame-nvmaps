package net.nvrams.mapping;

import net.nvrams.mapping.map.ChecksumMapping;
import net.nvrams.mapping.map.NVRamMap;
import net.nvrams.mapping.map.NVRamMapParser;
import net.nvrams.mapping.map.NVRamMapping;
import net.nvrams.mapping.map.NVRamMappings;
import net.nvrams.mapping.map.NVRamScoreMapping;
import net.nvrams.mapping.map.SparseMemory;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Resets the scores of played NVRAMs with the ones of https://github.com/syd711/nvrams.
 */
public class NVRamScoreResetTest {
  private static final Path RESOURCES = Path.of("src/test/resources/scorereset");

  private final NVRamMapParser parser = new NVRamMapParser("resources/maps/");

  @Test
  void resetsScoresAndKeepsSettings() throws IOException {
    for (String rom : List.of("afm_113b", "mm_109c", "taf_l7", "mb_106b", "tz_94h")) {
      assertScoresResetAndSettingsKept(rom);
    }
  }

  private void assertScoresResetAndSettingsKept(String rom) throws IOException {
    byte[] current = read("current", rom);
    byte[] template = read("template", rom);
    byte[] original = current.clone();

    byte[] result = parser.resetScores(rom, current, template);

    assertArrayEquals(original, current, "The input must not be modified");
    assertEquals(scores(rom, template), scores(rom, result));
    assertNotEquals(scores(rom, current), scores(rom, result));

    assertNotEquals(settings(rom, current), settings(rom, template));
    assertEquals(settings(rom, current), settings(rom, result));

    NVRamMap map = parser.getMap(rom);
    SparseMemory memory = parser.getMemory(map, result);
    for (ChecksumMapping checksum : map.getChecksumEntries()) {
      assertTrue(checksum.isValid(memory), "Invalid checksum " + checksum.getLabel());
    }
  }

  /** The buy-in scores of afm_113b are in a separate block, but are the same in both files. */
  @Test
  void changesOnlyScoreBlocks() throws IOException {
    assertOnlyRangeChanged("afm_113b", 7435, 7483);
    assertOnlyRangeChanged("mm_109c", 7465, 7508);
    assertOnlyRangeChanged("taf_l7", 7265, 7308);
    assertOnlyRangeChanged("mb_106b", 7315, 7358);
    assertOnlyRangeChanged("tz_94h", 7523, 7571);
  }

  private void assertOnlyRangeChanged(String rom, int first, int last) throws IOException {
    byte[] current = read("current", rom);
    byte[] template = read("template", rom);

    byte[] expected = current.clone();
    System.arraycopy(template, first, expected, first, last - first + 1);

    assertArrayEquals(expected, parser.resetScores(rom, current, template));
  }

  /** The NVRAM of Stern SAM does not start at address 0 and is little endian. */
  @Test
  void resetsScoresOfSternSam() throws IOException {
    String rom = "acd_170h";
    byte[] template = read("template", rom);
    NVRamMap map = parser.getMap(rom);
    int baseAddress = parser.nvramBaseAddress(map);
    assertNotEquals(0, baseAddress);

    // simulate a new highscore
    SparseMemory memory = parser.getMemory(map, template);
    NVRamScoreMapping score = map.getHighScores().getFirst();
    int address = score.getScore().offsets().getFirst();
    memory.updateMemory(address, new byte[]{(byte) (memory.getByte(address) ^ 1)});
    map.getChecksumEntries().stream()
        .filter(checksum -> checksum.coverage().contains(address))
        .forEach(checksum -> checksum.update(memory));
    byte[] current = parser.getDotNv(map, memory);
    assertNotEquals(scores(rom, template), scores(rom, current));

    assertArrayEquals(template, parser.resetScores(rom, current, template));
  }

  @Test
  void rejectsInvalidChecksums() throws IOException {
    byte[] current = read("current", "afm_113b");
    byte[] template = read("template", "afm_113b");
    byte[] broken = current.clone();
    broken[7435] ^= 1;

    assertThrows(IOException.class, () -> parser.resetScores("afm_113b", broken, template));
    assertThrows(IOException.class, () -> parser.resetScores("afm_113b", current, broken));
  }

  @Test
  void rejectsOtherSizes() throws IOException {
    byte[] current = read("current", "afm_113b");
    byte[] template = read("template", "afm_113b");
    byte[] small = Arrays.copyOf(current, 100);

    assertThrows(IOException.class, () -> parser.resetScores("afm_113b", current, Arrays.copyOf(template, template.length - 1)));
    assertThrows(IOException.class, () -> parser.resetScores("afm_113b", small, small.clone()));
  }

  @Test
  void rejectsTemplateOfOtherRom() throws IOException {
    byte[] current = read("current", "afm_113b");
    byte[] template = read("template", "mm_109c");

    assertThrows(IOException.class, () -> parser.resetScores("afm_113b", current, template));
  }

  @Test
  void supportsOnlyScoresWithChecksums() {
    assertTrue(parser.supportsScoreReset("afm_113b"));
    assertTrue(parser.supportsScoreReset("acd_170h"));
    // the map has no checksums for the scores
    assertFalse(parser.supportsScoreReset("bbnny_l2"));
    assertFalse(parser.supportsScoreReset("unknown_rom"));
    assertThrows(IOException.class, () -> parser.resetScores("bbnny_l2", new byte[8192], new byte[8192]));
    assertThrows(IOException.class, () -> parser.resetScores("unknown_rom", new byte[8192], new byte[8192]));
  }

  private byte[] read(String folder, String rom) throws IOException {
    return Files.readAllBytes(RESOURCES.resolve(folder).resolve(rom + ".nv"));
  }

  private List<String> scores(String rom, byte[] data) throws IOException {
    NVRamMap map = parser.getMap(rom);
    SparseMemory memory = parser.getMemory(map, data);
    return map.getHighScores().stream().map(score -> score.formatHighScore(memory, Locale.ENGLISH)).toList();
  }

  private List<String> settings(String rom, byte[] data) throws IOException {
    NVRamMap map = parser.getMap(rom);
    SparseMemory memory = parser.getMemory(map, data);
    List<String> values = new ArrayList<>();
    for (Map<String, NVRamMappings> groups : Arrays.asList(map.getAdjustments(), map.getAudits())) {
      if (groups == null) {
        continue;
      }
      for (NVRamMappings group : groups.values()) {
        for (NVRamMapping mapping : group.mappings()) {
          values.add(mapping.getLabel() + "=" + mapping.formatEntry(memory, Locale.ENGLISH));
        }
      }
    }
    return values;
  }
}

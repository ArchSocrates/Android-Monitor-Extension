package test.display;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Minimal SRT / WebVTT reader. */
final class Subtitles {
    private static final Pattern TIMES = Pattern.compile(
            "(?:(\\d+):)?(\\d{1,2}):(\\d{2})[,.](\\d{3})\\s*-->\\s*(?:(\\d+):)?(\\d{1,2}):(\\d{2})[,.](\\d{3})");

    private static final class Cue {
        int start, end;
        String text;
    }

    private final List<Cue> cues = new ArrayList<Cue>();

    static Subtitles parse(String file) {
        Subtitles result = new Subtitles();
        Cue cue = null;
        for (String line : file.replace("﻿", "").split("\r\n|\n|\r")) {
            Matcher m = TIMES.matcher(line);
            if (m.find()) {
                cue = new Cue();
                cue.start = millis(m, 1);
                cue.end = millis(m, 5);
                cue.text = "";
                result.cues.add(cue);
            } else if (line.trim().isEmpty()) {
                cue = null;
            } else if (cue != null) {
                String clean = line.replaceAll("<[^>]*>|\\{\\\\[^}]*\\}", "");
                cue.text = cue.text.isEmpty() ? clean : cue.text + "\n" + clean;
            }
        }
        return result;
    }

    private static int millis(Matcher m, int g) {
        int hours = m.group(g) == null ? 0 : Integer.parseInt(m.group(g));
        return ((hours * 60 + Integer.parseInt(m.group(g + 1))) * 60 + Integer.parseInt(m.group(g + 2))) * 1000
                + Integer.parseInt(m.group(g + 3));
    }

    int size() { return cues.size(); }

    String at(int position) {
        for (Cue c : cues) {
            if (position >= c.start && position < c.end) return c.text;
        }
        return "";
    }
}

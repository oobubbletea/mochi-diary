package com.localdiary.android;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.GZIPInputStream;

/** Compact frequency trie. Instances are immutable after loading. */
public final class DiaryLexicon {
    private final char[] letters;
    private final int[] firstChild;
    private final float[] scores;
    private final byte[] tags;
    private final double unknown;

    public DiaryLexicon(InputStream source) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(source)))) {
            int size = in.readInt();
            unknown = -Math.log(in.readInt());
            letters = new char[size];
            firstChild = new int[size + 1];
            scores = new float[size];
            tags = new byte[size];
            for (int i = 0; i < size; i++) {
                letters[i] = in.readChar();
                firstChild[i] = in.readInt();
                int freq = in.readInt();
                tags[i] = in.readByte();
                scores[i] = freq == 0 ? Float.NEGATIVE_INFINITY : (float)(Math.log(freq) + unknown);
            }
            firstChild[size] = size;
        }
    }

    private int lookup(String word) {
        int node = 0;
        for (int i = 0; i < word.length(); i++) {
            node = Arrays.binarySearch(letters, firstChild[node], firstChild[node + 1], word.charAt(i));
            if (node < 0) return -1;
        }
        return node;
    }

    public char partOfSpeech(String word) {
        int node = lookup(word);
        return node < 0 ? 0 : (char)(tags[node] & 127);
    }

    /** True when a Chinese Open WordNet sense belongs to a diary topic category. */
    public boolean hasTopicSense(String word) {
        int node = lookup(word);
        return node >= 0 && tags[node] < 0;
    }

    public List<String> segment(String text, java.util.Map<Character, List<String>> names) {
        int n = text.length();
        double[] best = new double[n + 1];
        int[] next = new int[n];
        for (int i = n - 1; i >= 0; i--) {
            next[i] = i + 1;
            best[i] = unknown + best[i + 1];
            int node = 0;
            for (int j = i; j < n; j++) {
                node = Arrays.binarySearch(letters, firstChild[node], firstChild[node + 1], text.charAt(j));
                if (node < 0) break;
                double candidate = scores[node] + best[j + 1];
                if (candidate >= best[i]) {
                    best[i] = candidate;
                    next[i] = j + 1;
                }
            }
            List<String> personal = names.get(text.charAt(i));
            if (personal != null) {
                for (String name : personal) {
                    if (!text.startsWith(name, i)) continue;
                    int end = i + name.length();
                    double candidate = unknown + Math.log(1000) + best[end];
                    if (candidate > best[i]) {
                        best[i] = candidate;
                        next[i] = end;
                    }
                }
            }
        }
        List<String> result = new ArrayList<>();
        for (int i = 0; i < n; i = next[i]) result.add(text.substring(i, next[i]));
        return result;
    }
}

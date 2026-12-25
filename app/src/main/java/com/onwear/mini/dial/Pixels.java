package com.onwear.mini.dial;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

import java.util.Map;

/** Characters and symbols made of square blocks, for faces in pixel art. Drawn in facetool/concepts/courage. */
final class Pixels {

    /** 6 x 9 blocks, the colon 2 wide. */
    private static final Map<Character, String> BIG = Map.ofEntries(
            Map.entry('0', ".####. ###### ##..## ##..## ##..## ##..## ##..## ###### .####."),
            Map.entry('1', "..##.. .###.. ####.. ..##.. ..##.. ..##.. ..##.. ###### ######"),
            Map.entry('2', ".####. ###### ##..## ....## ...### ..###. .###.. ###### ######"),
            Map.entry('3', ".####. ###### ##..## ....## ..###. ....## ##..## ###### .####."),
            Map.entry('4', "...### ..#### .##.## ##..## ##..## ###### ###### ....## ....##"),
            Map.entry('5', "###### ###### ##.... #####. ###### ....## ##..## ###### .####."),
            Map.entry('6', ".####. ###### ##.... #####. ###### ##..## ##..## ###### .####."),
            Map.entry('7', "###### ###### ....## ...##. ...##. ..##.. ..##.. ..##.. ..##.."),
            Map.entry('8', ".####. ###### ##..## ##..## .####. ##..## ##..## ###### .####."),
            Map.entry('9', ".####. ###### ##..## ##..## ###### .##### ....## ###### .####."),
            Map.entry(':', ".. .. ## ## .. ## ## .. .."));

    /** 5 high, mostly 3 wide. */
    private static final Map<Character, String> SMALL = Map.ofEntries(
            Map.entry('0', "### #.# #.# #.# ###"),
            Map.entry('1', ".#. ##. .#. .#. ###"),
            Map.entry('2', "### ..# ### #.. ###"),
            Map.entry('3', "### ..# .## ..# ###"),
            Map.entry('4', "#.# #.# ### ..# ..#"),
            Map.entry('5', "### #.. ### ..# ###"),
            Map.entry('6', "### #.. ### #.# ###"),
            Map.entry('7', "### ..# .#. .#. .#."),
            Map.entry('8', "### #.# ### #.# ###"),
            Map.entry('9', "### #.# ### ..# ###"),
            Map.entry('A', "### #.# ### #.# #.#"),
            Map.entry('D', "##. #.# #.# #.# ##."),
            Map.entry('E', "### #.. ##. #.. ###"),
            Map.entry('F', "### #.. ##. #.. #.."),
            Map.entry('H', "#.# #.# ### #.# #.#"),
            Map.entry('I', "### .#. .#. .#. ###"),
            Map.entry('M', "#...# ##.## #.#.# #...# #...#"),
            Map.entry('N', "#..# ##.# #.## #..# #..#"),
            Map.entry('O', "### #.# #.# #.# ###"),
            Map.entry('R', "##. #.# ##. #.# #.#"),
            Map.entry('S', "### #.. ### ..# ###"),
            Map.entry('T', "### .#. .#. .#. .#."),
            Map.entry('U', "#.# #.# #.# #.# ###"),
            Map.entry('W', "#...# #...# #.#.# ##.## #...#"),
            Map.entry('Y', "#.# #.# ### .#. .#."),
            Map.entry('-', "... ... ### ... ..."),
            Map.entry('°', ".#. #.# .#. ... ..."),
            Map.entry(':', ". # . # ."));

    static final String[] PAW = "..#.#.. #.#.#.# #.....# ..###.. .#####. .#####. ..#.#..".split(" ");
    static final String[] HEART = ".##.##. ####### ####### .#####. ..###.. ...#...".split(" ");
    static final String[] BOLT = "..## .##. #### .##. ##.. #...".split(" ");

    private Pixels() {
    }

    static String[] glyph(char c, boolean big) {
        String s = (big ? BIG : SMALL).get(c);
        return (s == null ? SMALL.get('-') : s).split(" ");
    }

    /** Width in blocks, with one free block after every character. */
    static int width(String s, boolean big) {
        int w = 0;
        for (char c : s.toCharArray()) {
            w += glyph(c, big)[0].length() + 1;
        }
        return w;
    }

    static void text(Canvas canvas, Paint paint, String s, boolean big, float x, float y, int block) {
        for (char c : s.toCharArray()) {
            String[] rows = glyph(c, big);
            draw(canvas, paint, rows, x, y, block);
            x += (rows[0].length() + 1) * block;
        }
    }

    static void draw(Canvas canvas, Paint paint, String[] rows, float x, float y, int block) {
        Path all = new Path(); // in one go, or enlarged previews show hairlines between the blocks
        for (int j = 0; j < rows.length; j++) {
            for (int i = 0; i < rows[j].length(); i++) {
                int from = i;
                while (i < rows[j].length() && rows[j].charAt(i) == '#') {
                    i++;
                }
                if (i > from) {
                    all.addRect(x + from * block, y + j * block, x + i * block, y + (j + 1) * block, Path.Direction.CW);
                }
            }
        }
        canvas.drawPath(all, paint);
    }
}

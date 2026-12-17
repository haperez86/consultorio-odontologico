package com.sonrisa.documents.importer;

import com.sonrisa.documents.core.DocumentContent.Block;
import com.sonrisa.documents.core.DocumentContent.Cell;
import com.sonrisa.documents.core.DocumentContent.ParagraphBlock;
import com.sonrisa.documents.core.DocumentContent.Run;
import com.sonrisa.documents.core.DocumentContent.TableBlock;
import java.util.ArrayList;
import java.util.List;

/** The printed text of converted blocks, one line per paragraph in reading order; a field prints as a blank. */
final class PlainLines {

	private PlainLines() {
	}

	static List<String> of(List<Block> blocks) {
		List<String> lines = new ArrayList<>();
		collect(blocks, lines);
		return lines;
	}

	private static void collect(List<Block> blocks, List<String> lines) {
		for (Block block : blocks) {
			if (block instanceof ParagraphBlock p) {
				StringBuilder sb = new StringBuilder();
				for (Run run : p.runs()) {
					sb.append(run.fieldKey() != null ? "____" : run.text());
				}
				lines.add(sb.toString());
			}
			else if (block instanceof TableBlock t) {
				for (List<Cell> row : t.rows()) {
					for (Cell cell : row) {
						collect(cell.blocks(), lines);
					}
				}
			}
		}
	}
}

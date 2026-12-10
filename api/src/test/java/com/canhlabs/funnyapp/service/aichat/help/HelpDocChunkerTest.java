package com.canhlabs.funnyapp.service.aichat.help;

import com.canhlabs.funnyapp.service.aichat.help.HelpDocChunker.Chunk;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class HelpDocChunkerTest {

    private static final String FM = "---\ntitle: Xem video\naudience: all\nkeywords: a, b\n---\n";

    @Test
    void validDoc_introAndHeadingPaths() {
        String md = FM + "# Xem video\n\nGiới thiệu.\n\n## Feed\n\nNội dung feed.\n\n### Lọc\n\nLọc theo tag.\n\n## Player\n\nPhát video.\n";
        List<Chunk> c = HelpDocChunker.chunk("user/video.md", md);

        assertThat(c).extracting(Chunk::heading).containsExactly(
                "Xem video", "Xem video › Feed", "Xem video › Feed › Lọc", "Xem video › Player");
        assertThat(c.get(0).content()).isEqualTo("Giới thiệu.");
        assertThat(c.get(1).content()).isEqualTo("Nội dung feed.");
        assertThat(c).allSatisfy(x -> {
            assertThat(x.audience()).isEqualTo("all");
            assertThat(x.title()).isEqualTo("Xem video");
            assertThat(x.source()).isEqualTo("user/video.md");
            assertThat(x.part()).isZero();
        });
        assertThat(c.get(2).text()).isEqualTo("Xem video\nXem video › Feed › Lọc\nLọc theo tag.");
    }

    @Test
    void invalidFrontMatter_isSkipped() {
        assertThat(HelpDocChunker.chunk("a.md", "## no front matter\ntext")).isEmpty();
        assertThat(HelpDocChunker.chunk("a.md", "---\ntitle: T\naudience: all\n## never closed")).isEmpty();
        assertThat(HelpDocChunker.chunk("a.md", "---\naudience: all\n---\ntext")).isEmpty();
        assertThat(HelpDocChunker.chunk("a.md", "---\ntitle: T\naudience: root\n---\ntext")).isEmpty();
        assertThat(HelpDocChunker.chunk("a.md", "---\ntitle: T\n---\ntext")).isEmpty();
        assertThat(HelpDocChunker.chunk("a.md", null)).isEmpty();
    }

    @Test
    void adminAudienceAndQuotedTitle() {
        List<Chunk> c = HelpDocChunker.chunk("a.md", "---\r\ntitle: \"Quản trị\"\r\naudience: admin\r\n---\r\n## Mục\r\nNội dung\r\n");
        assertThat(c).hasSize(1);
        assertThat(c.get(0).audience()).isEqualTo("admin");
        assertThat(c.get(0).heading()).isEqualTo("Quản trị › Mục");
    }

    @Test
    void emptySections_areDropped() {
        List<Chunk> c = HelpDocChunker.chunk("a.md", FM + "## Cha\n### Con\nNội dung\n");
        assertThat(c).extracting(Chunk::heading).containsExactly("Xem video › Cha › Con");
    }

    @Test
    void longSection_splitsOnParagraphsWithOneParagraphOverlap() {
        StringBuilder body = new StringBuilder("## Dài\n\n");
        for (int i = 0; i < 6; i++) {
            body.append("Đoạn ").append(i).append(' ').append("x".repeat(600)).append("\n\n");
        }
        List<Chunk> c = HelpDocChunker.chunk("a.md", FM + body);

        assertThat(c.size()).isGreaterThan(2);
        assertThat(c).extracting(Chunk::part).containsExactlyElementsOf(java.util.stream.IntStream.range(0, c.size()).boxed().toList());
        assertThat(c).allSatisfy(x -> assertThat(x.content().length()).isLessThanOrEqualTo(HelpDocChunker.MAX_CHARS));
        for (int i = 1; i < c.size(); i++) {
            String[] prev = c.get(i - 1).content().split("\n\n");
            String[] cur = c.get(i).content().split("\n\n");
            assertThat(cur[0]).isEqualTo(prev[prev.length - 1]);
        }
        assertThat(c.get(c.size() - 1).content()).contains("Đoạn 5");
    }

    @Test
    void oversizedSingleParagraph_staysWhole() {
        List<Chunk> c = HelpDocChunker.chunk("a.md", FM + "## Một\n\n" + "y".repeat(2000) + "\n");
        assertThat(c).hasSize(1);
    }

    @Test
    void headingInsideCodeFence_doesNotSplit() {
        String md = FM + "## Lệnh\n\nChạy:\n\n```bash\n## not a heading\n### nor this\n\nnext\n```\n\nXong.\n";
        List<Chunk> c = HelpDocChunker.chunk("a.md", md);
        assertThat(c).hasSize(1);
        assertThat(c.get(0).content()).contains("## not a heading").contains("Xong.");
    }

    @Test
    void duplicateHeadings_getDistinctParts() {
        List<Chunk> c = HelpDocChunker.chunk("a.md", FM + "## Lỗi\nMột\n## Lỗi\nHai\n");
        assertThat(c).extracting(Chunk::part).containsExactly(0, 1);
    }

    @Test
    void hashes_areDeterministicAndFollowText() {
        String md = FM + "## A\nmột\n## B\nhai\n";
        List<Chunk> first = HelpDocChunker.chunk("a.md", md);
        List<Chunk> second = HelpDocChunker.chunk("a.md", md);
        assertThat(first).isEqualTo(second);
        assertThat(first.get(0).hash()).hasSize(64).isNotEqualTo(first.get(1).hash());
        List<Chunk> changed = HelpDocChunker.chunk("a.md", FM + "## A\nmột đổi\n## B\nhai\n");
        assertThat(changed.get(0).hash()).isNotEqualTo(first.get(0).hash());
        assertThat(changed.get(1).hash()).isEqualTo(first.get(1).hash());
    }
}

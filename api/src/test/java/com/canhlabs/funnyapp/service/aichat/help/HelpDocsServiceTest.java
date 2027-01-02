package com.canhlabs.funnyapp.service.aichat.help;

import com.canhlabs.funnyapp.service.aichat.AiChatProperties;
import com.canhlabs.funnyapp.client.OpenAiClient;
import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.repo.AiChatUsageRepository;
import com.canhlabs.funnyapp.repo.HelpChunkRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class HelpDocsServiceTest {

    static final String MODEL = "text-embedding-3-small";

    HelpChunkRepository repo = mock(HelpChunkRepository.class);
    AiChatUsageRepository usage = mock(AiChatUsageRepository.class);
    OpenAiClient openAi = mock(OpenAiClient.class);
    AppProperties props = new AppProperties();
    AiChatProperties aiChatProps = new AiChatProperties();
    List<HelpDocsService.DocFile> docs = new ArrayList<>();
    HelpDocsService service;

    @BeforeEach
    void setUp() {
        props.setGptKey("sk-test");
        service = new HelpDocsService(repo, usage, openAi, props, aiChatProps) {
            @Override
            List<DocFile> readDocs() {
                return docs;
            }
        };
        service.callIntervalMillis = 0;
        docs.add(new HelpDocsService.DocFile("a.md", "---\ntitle: T\naudience: all\n---\n## A\nmột\n## B\nhai\n"));
        when(openAi.embed(anyString(), anyString())).thenReturn(new OpenAiClient.EmbeddingResult(new float[]{1f}, 4));
    }

    private record Key(Long id, String source, String heading, Integer part, String textHash, String model,
                       String audience)
            implements HelpChunkRepository.KeyRow {
        Key(Long id, String source, String heading, Integer part, String textHash, String model) {
            this(id, source, heading, part, textHash, model, "all");
        }

        public String getAudience() {
            return audience;
        }

        public Long getId() {
            return id;
        }

        public String getSource() {
            return source;
        }

        public String getHeading() {
            return heading;
        }

        public Integer getPart() {
            return part;
        }

        public String getTextHash() {
            return textHash;
        }

        public String getModel() {
            return model;
        }
    }

    private Key keyOf(long id, HelpDocChunker.Chunk c, String model) {
        return new Key(id, c.source(), c.heading(), c.part(), c.hash(), model);
    }

    @Test
    void noKey_makesNoCalls() {
        props.setGptKey(" ");
        assertThat(service.syncHelp()).isEqualTo(new HelpDocsService.SyncResult(0, 0, 0, 0));
        verifyNoInteractions(repo, openAi, usage);
    }

    @Test
    void newChunks_areEmbeddedUpsertedAndCosted() {
        when(repo.listKeys()).thenReturn(List.of());

        var r = service.syncHelp();

        assertThat(r).isEqualTo(new HelpDocsService.SyncResult(2, 0, 0, 0));
        verify(repo).upsert(eq("a.md"), eq("T › A"), eq(0), eq("all"), eq("T"), eq("một"), anyString(), eq(MODEL), eq("[1.0]"));
        verify(usage, org.mockito.Mockito.times(2)).increment(eq(0L), any(), eq(0), eq(4L), eq(0L), anyLong());
        verify(repo, never()).deleteByIds(any());
    }

    @Test
    void onlyChangedChunks_areEmbedded_andRemovedOnesDeleted() {
        var chunks = HelpDocChunker.chunk("a.md", docs.get(0).content());
        when(repo.listKeys()).thenReturn(List.of(
                keyOf(1, chunks.get(0), MODEL),
                new Key(2L, "a.md", "T › B", 0, "stale-hash", MODEL),
                new Key(3L, "gone.md", "X", 0, "h", MODEL)));

        var r = service.syncHelp();

        assertThat(r).isEqualTo(new HelpDocsService.SyncResult(1, 0, 1, 1));
        verify(openAi, org.mockito.Mockito.times(1)).embed(anyString(), anyString());
        verify(repo).upsert(eq("a.md"), eq("T › B"), anyInt(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString());
        verify(repo).deleteByIds(List.of(3L));
    }

    @Test
    void audienceChangedToAdmin_sameText_rowIsRewritten() {
        docs.clear();
        docs.add(new HelpDocsService.DocFile("a.md", "---\ntitle: T\naudience: admin\n---\n## A\nmột\n"));
        var chunk = HelpDocChunker.chunk("a.md", docs.get(0).content()).get(0);
        when(repo.listKeys()).thenReturn(List.of(
                new Key(1L, chunk.source(), chunk.heading(), chunk.part(), chunk.hash(), MODEL, "all")));

        var r = service.syncHelp();

        assertThat(r.embedded()).isEqualTo(1);
        assertThat(r.unchanged()).isZero();
        verify(repo).upsert(eq("a.md"), eq("T › A"), eq(0), eq("admin"), anyString(), anyString(), anyString(),
                eq(MODEL), anyString());
    }

    @Test
    void sameAudienceAndText_isUnchanged() {
        var chunks = HelpDocChunker.chunk("a.md", docs.get(0).content());
        when(repo.listKeys()).thenReturn(List.of(keyOf(1, chunks.get(0), MODEL), keyOf(2, chunks.get(1), MODEL)));

        assertThat(service.syncHelp().unchanged()).isEqualTo(2);
        verify(openAi, never()).embed(anyString(), anyString());
    }

    @Test
    void otherModel_isReEmbedded() {
        var chunks = HelpDocChunker.chunk("a.md", docs.get(0).content());
        when(repo.listKeys()).thenReturn(List.of(keyOf(1, chunks.get(0), "old-model"), keyOf(2, chunks.get(1), MODEL)));

        assertThat(service.syncHelp().embedded()).isEqualTo(1);
    }

    @Test
    void failingChunk_isCountedAndSyncContinues() {
        when(repo.listKeys()).thenReturn(List.of());
        when(openAi.embed(anyString(), org.mockito.ArgumentMatchers.contains("một"))).thenThrow(new IllegalStateException("boom"));

        assertThat(service.syncHelp()).isEqualTo(new HelpDocsService.SyncResult(1, 1, 0, 0));
    }

    @Test
    void noDocs_deletesEverythingStored() {
        docs.clear();
        when(repo.listKeys()).thenReturn(List.of(new Key(9L, "a.md", "T", 0, "h", MODEL)));

        assertThat(service.syncHelp().deleted()).isEqualTo(1);
        verify(repo).deleteByIds(List.of(9L));
    }

    @Test
    void unreadableDocs_returnZeros() {
        var broken = new HelpDocsService(repo, usage, openAi, props, aiChatProps) {
            @Override
            List<DocFile> readDocs() throws IOException {
                throw new IOException("x");
            }
        };
        assertThat(broken.syncHelp()).isEqualTo(new HelpDocsService.SyncResult(0, 0, 0, 0));
        verify(repo, never()).listKeys();
    }

    @Test
    void readDocs_onClasspathWithoutHelpDir_isEmptyOrValid() throws Exception {
        var real = new HelpDocsService(repo, usage, openAi, props, aiChatProps);
        assertThat(real.readDocs()).allSatisfy(d -> assertThat(d.source()).endsWith(".md"));
    }

    @Test
    void sourceOf_stripsClasspathPrefix() {
        assertThat(HelpDocsService.sourceOf("file:/x/target/classes/help/user/a.md")).isEqualTo("user/a.md");
        assertThat(HelpDocsService.sourceOf("jar:nested:/app.jar/!BOOT-INF/classes/!/help/b.md")).isEqualTo("b.md");
        assertThat(HelpDocsService.sourceOf("weird.md")).isEqualTo("weird.md");
    }

    @Test
    void reindexAll_withoutKey_doesNothing() {
        props.setGptKey(null);
        service.reindexAll();
        verifyNoInteractions(repo);
    }

    @Test
    void reindexAll_dropsChunks() {
        service.reindexAll();
        verify(repo).deleteAllInBatch();
    }
}

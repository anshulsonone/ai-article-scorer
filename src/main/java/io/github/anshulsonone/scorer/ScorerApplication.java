package io.github.anshulsonone.scorer;

import io.github.anshulsonone.scorer.ai.AiProvider;
import io.github.anshulsonone.scorer.ai.OfflineProvider;
import io.github.anshulsonone.scorer.ai.OpenAiProvider;
import io.github.anshulsonone.scorer.demo.Samples;
import io.github.anshulsonone.scorer.pipeline.ArticleScorer;
import io.github.anshulsonone.scorer.pipeline.CorpusStore;
import io.github.anshulsonone.scorer.pipeline.ScoringConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class ScorerApplication {

    private static final Logger log = LoggerFactory.getLogger(ScorerApplication.class);

    public static void main(String[] args) {
        SpringApplication.run(ScorerApplication.class, args);
    }

    /** OpenAI when OPENAI_API_KEY is set, otherwise the offline heuristics. */
    @Bean
    AiProvider aiProvider(@Value("${openai.api-key:${OPENAI_API_KEY:}}") String apiKey,
                          @Value("${openai.base-url:https://api.openai.com/v1}") String baseUrl,
                          @Value("${openai.chat-model:gpt-4o-mini}") String chatModel,
                          @Value("${openai.embedding-model:text-embedding-3-small}") String embeddingModel) {
        if (apiKey == null || apiKey.isBlank()) {
            log.info("No OPENAI_API_KEY set: using offline heuristics");
            return new OfflineProvider();
        }
        log.info("Using OpenAI ({} + {})", chatModel, embeddingModel);
        return new OpenAiProvider(apiKey, baseUrl, chatModel, embeddingModel);
    }

    @Bean
    CorpusStore corpusStore(AiProvider provider) {
        CorpusStore store = new CorpusStore();
        Samples.corpus().forEach(a -> store.publish(a, provider));
        return store;
    }

    @Bean
    ArticleScorer articleScorer(AiProvider provider, CorpusStore corpus) {
        return new ArticleScorer(provider, corpus, ScoringConfig.defaults());
    }
}

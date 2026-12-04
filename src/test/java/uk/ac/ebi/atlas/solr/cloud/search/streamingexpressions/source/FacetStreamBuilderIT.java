package uk.ac.ebi.atlas.solr.cloud.search.streamingexpressions.source;

// The correct way of doing these tests is by creating an EmbeddedSolrServer with a set of documents to have an
// analytics collection fixture but, alas!, streaming expressions only work in SolrCloud so we use the instance in lime

import org.apache.solr.client.solrj.SolrQuery;
import org.apache.solr.client.solrj.io.Tuple;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import uk.ac.ebi.atlas.configuration.TestConfig;
import uk.ac.ebi.atlas.solr.cloud.SolrCloudCollectionProxyFactory;
import uk.ac.ebi.atlas.solr.cloud.TupleStreamer;
import uk.ac.ebi.atlas.solr.cloud.collections.BulkAnalyticsCollectionProxy;
import uk.ac.ebi.atlas.solr.cloud.search.SolrQueryBuilder;

import javax.inject.Inject;
import java.util.stream.IntStream;

import static java.util.stream.Collectors.toList;
import static java.util.stream.Collectors.toSet;
import static org.assertj.core.api.Assertions.assertThat;
import static uk.ac.ebi.atlas.solr.cloud.collections.BulkAnalyticsCollectionProxy.ASSAY_GROUP_ID;
import static uk.ac.ebi.atlas.solr.cloud.collections.BulkAnalyticsCollectionProxy.BIOENTITY_IDENTIFIER;
import static uk.ac.ebi.atlas.solr.cloud.collections.BulkAnalyticsCollectionProxy.EXPERIMENT_ACCESSION;
import static uk.ac.ebi.atlas.solr.cloud.collections.BulkAnalyticsCollectionProxy.EXPRESSION_LEVEL;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = TestConfig.class)
class FacetStreamBuilderIT {
    private static final String E_MTAB_5214 = "E-MTAB-5214";
    private static final int SORT_LIMIT = 100;
    private static final int SUBSET_LIMIT = 500;

    @Inject
    private SolrCloudCollectionProxyFactory collectionProxyFactory;

    private BulkAnalyticsCollectionProxy bulkAnalyticsCollectionProxy;

    @BeforeEach
    void setUp() {
        bulkAnalyticsCollectionProxy = collectionProxyFactory.create(BulkAnalyticsCollectionProxy.class);
    }

    @Test
    @DisplayName("Narrower query results is a subset of the broader query results")
    void filtersAndQueriesRestrictResults() {
        var assayGroups = IntStream.range(1, 16).boxed().map(i -> "g" + i).collect(toSet());

        var broadQuery =
                new SolrQueryBuilder<BulkAnalyticsCollectionProxy>()
                        .addFilterFieldByTerm(EXPERIMENT_ACCESSION, E_MTAB_5214)
                        .addFilterFieldByTerm(ASSAY_GROUP_ID, assayGroups)
                        .addFilterFieldByRangeMin(EXPRESSION_LEVEL, 10.0)
                        .build();

        var narrowQuery =
                new SolrQueryBuilder<BulkAnalyticsCollectionProxy>()
                        .addFilterFieldByTerm(EXPERIMENT_ACCESSION, E_MTAB_5214)
                        .addFilterFieldByTerm(ASSAY_GROUP_ID, assayGroups)
                        .addFilterFieldByRangeMin(EXPRESSION_LEVEL, 10.0)
                        .addFilterFieldByRangeMinMax(EXPRESSION_LEVEL, 300.0, 600.0)
                        .build();

        try (var broadQueryStreamer =
                     TupleStreamer.of(
                             new FacetStreamBuilder<>(bulkAnalyticsCollectionProxy, BIOENTITY_IDENTIFIER)
                                     .withQuery(broadQuery)
                                     .sortByCountsAscending()
                                     .withLimit(SUBSET_LIMIT)
                                     .build());
             var narrowQueryStreamer =
                     TupleStreamer.of(
                             new FacetStreamBuilder<>(bulkAnalyticsCollectionProxy, BIOENTITY_IDENTIFIER)
                                     .withQuery(narrowQuery)
                                     .sortByCountsAscending()
                                     .withLimit(SUBSET_LIMIT)
                                     .build())) {

            var broadQueryResults = broadQueryStreamer.get().map(Tuple::getFields).collect(toList());
            var narrowQueryResults = narrowQueryStreamer.get().map(Tuple::getFields).collect(toList());

            assertThat(broadQueryResults.size()).isLessThan(SUBSET_LIMIT);
            assertThat(narrowQueryResults.size()).isLessThan(SUBSET_LIMIT);
            assertThat(broadQueryResults.size()).isGreaterThan(narrowQueryResults.size());

            assertThat(broadQueryResults).extracting(BIOENTITY_IDENTIFIER.name())
                    .contains(
                            narrowQueryResults.stream()
                                    .map(tupleMap -> tupleMap.get(BIOENTITY_IDENTIFIER.name())).toArray());
        }
    }

    @Test
    void includeAverage() {
        // We need to specify a baseline experiment, otherwise avg(abs(expression_level)) will be 0
        var solrQuery = experimentQuery();
        try (var filteredByExperimentStreamer =
                     TupleStreamer.of(new FacetStreamBuilder<>(bulkAnalyticsCollectionProxy, BIOENTITY_IDENTIFIER)
                            .withQuery(solrQuery)
                            .withAbsoluteAverageOf(EXPRESSION_LEVEL)
                            .sortByCountsAscending()
                            .withLimit(SORT_LIMIT)
                            .build())) {
            filteredByExperimentStreamer.get().forEach(
                    tuple -> assertThat(tuple.getDouble("avg(abs(expression_level))")).isNotNull().isGreaterThan(0));
        }
    }

    @Test
    void sortByCountsAscending() {
        try (var streamer =
                     TupleStreamer.of(new FacetStreamBuilder<>(bulkAnalyticsCollectionProxy, BIOENTITY_IDENTIFIER)
                            .withQuery(experimentQuery())
                            .sortByCountsAscending()
                            .withLimit(SORT_LIMIT)
                            .build())) {

            var results = streamer.get().collect(toList());

            for (var i = 0; i < results.size() - 1; i++) {
                assertThat(results.get(i).getLong("count(*)"))
                        .isLessThanOrEqualTo(results.get(i + 1).getLong("count(*)"));
            }

        }
    }

    @Test
    void sortByCountsDescending() {
        try (var streamer =
                     TupleStreamer.of(new FacetStreamBuilder<>(bulkAnalyticsCollectionProxy, BIOENTITY_IDENTIFIER)
                             .withQuery(experimentQuery())
                             .sortByCountsDescending()
                             .withLimit(SORT_LIMIT)
                             .build())) {

            var results = streamer.get().collect(toList());

            for (var i = 0; i < results.size() - 1; i++) {
                assertThat(results.get(i).getLong("count(*)"))
                        .isGreaterThanOrEqualTo(results.get(i + 1).getLong("count(*)"));
            }

        }
    }

    @Test
    void sortByAverage() {
        try (var streamer =
                     TupleStreamer.of(new FacetStreamBuilder<>(bulkAnalyticsCollectionProxy, BIOENTITY_IDENTIFIER)
                            .withQuery(experimentQuery())
                            .sortByAbsoluteAverageDescending(EXPRESSION_LEVEL)
                            .withLimit(SORT_LIMIT)
                            .build())) {

            var results = streamer.get().collect(toList());

            for (var i = 0; i < results.size() - 1; i++) {
                assertThat(results.get(i).getDouble("avg(abs(" + EXPRESSION_LEVEL.name() + "))"))
                        .isGreaterThanOrEqualTo(
                                results.get(i + 1).getDouble(
                                        "avg(abs(" + EXPRESSION_LEVEL.name() + "))"));
            }

        }
    }

    private static SolrQuery experimentQuery() {
        return new SolrQueryBuilder<BulkAnalyticsCollectionProxy>()
                .addFilterFieldByTerm(EXPERIMENT_ACCESSION, E_MTAB_5214)
                .build();
    }
}

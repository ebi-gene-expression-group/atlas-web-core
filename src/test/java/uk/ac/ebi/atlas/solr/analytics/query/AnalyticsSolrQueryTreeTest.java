package uk.ac.ebi.atlas.solr.analytics.query;

import org.junit.Test;
import uk.ac.ebi.atlas.search.SemanticQuery;
import uk.ac.ebi.atlas.search.SemanticQueryTerm;

import static org.apache.solr.client.solrj.util.ClientUtils.escapeQueryChars;
import static org.assertj.core.api.Assertions.assertThat;

public class AnalyticsSolrQueryTreeTest {
    @Test
    public void freeTextIsSearchedFirstInBioentityIdentifierAndSymbol() {
        AnalyticsSolrQueryTree subject =
                AnalyticsSolrQueryTree.createForIdentifierSearch(SemanticQuery.create("SLC4A4"));

        assertThat(subject.toQueryPlan())
                .hasSize(4);
        assertThat(subject.toQueryPlan().subList(0, 2))
                .containsExactly("bioentity_identifier_search:\"SLC4A4\"", "keyword_symbol:\"SLC4A4\"");
    }

    @Test
    public void searchValueCannotCloseTheQuotedPhrase() {
        String value = "ASPM\" OR species:*";
        AnalyticsSolrQueryTree subject = new AnalyticsSolrQueryTree("identifier_search", value);

        assertThat(subject.toString())
                .isEqualTo("identifier_search:\"" + escapeQueryChars(value) + "\"");
    }

    @Test
    public void categoryCannotChangeTheQueryStructure() {
        String category = "symbol\" OR species:*";
        String value = "ASPM";
        AnalyticsSolrQueryTree subject =
                AnalyticsSolrQueryTree.createForIdentifierSearch(
                        SemanticQuery.create(SemanticQueryTerm.create(value, category)));

        assertThat(subject.toString())
                .isEqualTo(escapeQueryChars("keyword_" + category) + ":\"" + escapeQueryChars(value) + "\"");
    }
}

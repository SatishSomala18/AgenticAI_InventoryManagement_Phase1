package com.example.inventarymanagement.dto;

import com.example.inventarymanagement.enums.Category;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RagDtoTest {

    @Test
    void ragAskRequest_setAndGetQuestion() {
        RagAskRequest req = new RagAskRequest();
        req.setQuestion("What is the reorder point?");
        assertThat(req.getQuestion()).isEqualTo("What is the reorder point?");
    }

    @Test
    void ragAskResponse_defaultConstructor_hasEmptySourceDocuments() {
        RagAskResponse resp = new RagAskResponse();
        assertThat(resp.getAnswer()).isNull();
        assertThat(resp.getSourceDocuments()).isEmpty();
    }

    @Test
    void ragAskResponse_answerConstructor_setsAnswer() {
        RagAskResponse resp = new RagAskResponse("Some answer");
        assertThat(resp.getAnswer()).isEqualTo("Some answer");
        assertThat(resp.getSourceDocuments()).isEmpty();
    }

    @Test
    void ragAskResponse_fullConstructor_setsAll() {
        List<String> docs = List.of("doc1", "doc2");
        RagAskResponse resp = new RagAskResponse("Answer", docs);
        assertThat(resp.getAnswer()).isEqualTo("Answer");
        assertThat(resp.getSourceDocuments()).containsExactly("doc1", "doc2");
    }

    @Test
    void ragAskResponse_setNullSourceDocuments_returnsEmptyList() {
        RagAskResponse resp = new RagAskResponse();
        resp.setSourceDocuments(null);
        assertThat(resp.getSourceDocuments()).isEmpty();
    }

    @Test
    void ragAskResponse_setAnswerAndDocs_updatesFields() {
        RagAskResponse resp = new RagAskResponse();
        resp.setAnswer("New answer");
        resp.setSourceDocuments(List.of("chunk1"));
        assertThat(resp.getAnswer()).isEqualTo("New answer");
        assertThat(resp.getSourceDocuments()).containsExactly("chunk1");
    }

    @Test
    void productUpdateRequest_settersAndGetters() {
        ProductUpdateRequest req = new ProductUpdateRequest();
        req.setName("Widget");
        req.setCategory(Category.ELECTRONICS);
        req.setUnitPrice(BigDecimal.valueOf(19.99));
        req.setCostPrice(BigDecimal.valueOf(12.00));
        req.setUnitOfMeasure("units");
        req.setReorderPoint(5);
        req.setReorderQuantity(20);

        assertThat(req.getName()).isEqualTo("Widget");
        assertThat(req.getCategory()).isEqualTo(Category.ELECTRONICS);
        assertThat(req.getUnitPrice()).isEqualByComparingTo(BigDecimal.valueOf(19.99));
        assertThat(req.getCostPrice()).isEqualByComparingTo(BigDecimal.valueOf(12.00));
        assertThat(req.getUnitOfMeasure()).isEqualTo("units");
        assertThat(req.getReorderPoint()).isEqualTo(5);
        assertThat(req.getReorderQuantity()).isEqualTo(20);
    }
}

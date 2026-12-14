package uk.gov.hmcts.reform.civil.consumer;

import au.com.dius.pact.consumer.dsl.PactDslWithProvider;
import au.com.dius.pact.consumer.junit.MockServerConfig;
import au.com.dius.pact.consumer.junit5.PactTestFor;
import au.com.dius.pact.core.model.PactSpecVersion;
import au.com.dius.pact.core.model.V4Pact;
import au.com.dius.pact.core.model.annotations.Pact;
import org.apache.http.HttpStatus;
import org.apache.hc.client5.http.entity.mime.ByteArrayBody;
import org.apache.hc.client5.http.entity.mime.FormBodyPart;
import org.apache.hc.client5.http.entity.mime.FormBodyPartBuilder;
import org.apache.hc.client5.http.entity.mime.MultipartEntityBuilder;
import org.apache.hc.client5.http.entity.mime.StringBody;
import org.apache.hc.core5.http.ContentType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.TestPropertySource;
import uk.gov.hmcts.reform.civil.documentmanagement.DocumentManagementService;
import uk.gov.hmcts.reform.civil.documentmanagement.model.Document;
import uk.gov.hmcts.reform.civil.config.DocmosisConfiguration;
import uk.gov.hmcts.reform.civil.helpers.ResourceReader;
import uk.gov.hmcts.reform.civil.service.docmosis.DocmosisTemplates;
import uk.gov.hmcts.reform.civil.service.docmosis.DocumentGeneratorService;
import uk.gov.hmcts.reform.civil.service.DocumentConversionService;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.is;
import static org.mockito.Mockito.when;

@Import({DocumentConversionService.class, DocumentGeneratorService.class, DocmosisConfiguration.class})
@PactTestFor(providerName = "docmosis_render", pactVersion = PactSpecVersion.V4)
@MockServerConfig(hostInterface = "localhost", port = "6660")
@TestPropertySource(properties = {"docmosis.tornado.key=accessKey", "docmosis.tornado.url=http://localhost:6660"})
public class DocmosisApiConsumerTest extends BaseContractTest {

    public static final String ENDPOINT = "/rs/render";
    public static final String CONVERT_ENDPOINT = "/rs/convert";
    private static final String SOURCE_FILE_NAME = "source-document.docx";
    private static final String CONVERTED_FILE_NAME = "source-document.pdf";
    private static final String DOCUMENT_URL = "http://dm-store/documents/document-id";

    private static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    private static final DocmosisTemplates TEMPLATE = DocmosisTemplates.BLANK_TEMPLATE_BEFORE_HEARING_DOCX;
    private static final Map<String, Object> TEMPLATE_DATA = Map.of(
        "caseNumber", "1712345678901234", "claimant1Name", "Alex Example", "defendant1Name", "Sam Example",
        "courtName", "Example County Court", "judgeNameTitle", "District Judge Example"
    );

    @Autowired
    private DocumentGeneratorService documentGeneratorService;

    @Autowired
    private DocumentConversionService documentConversionService;

    @MockitoBean
    private DocumentManagementService documentManagementService;

    @Pact(consumer = "civil_service")
    public V4Pact postCreateDocumentRequest(PactDslWithProvider builder)
        throws IOException {
        return renderPact(builder, "pdf", "application/pdf", getResponse());
    }

    @Pact(consumer = "civil_service")
    public V4Pact renderWordDocument(PactDslWithProvider builder) throws IOException {
        return renderPact(builder, "docx", DOCX, sourceDocumentBytes());
    }

    @Pact(consumer = "civil_service")
    public V4Pact postConvertDocumentRequest(PactDslWithProvider builder) throws IOException {
        return builder
            .uponReceiving("a convert document request")
            .path(CONVERT_ENDPOINT)
            .method(HttpMethod.POST.toString())
            .body(MultipartEntityBuilder.create()
                      .setBoundary("civil-docmosis-pact")
                      .addPart(textPart("accessKey", "accessKey"))
                      .addPart(textPart("outputName", CONVERTED_FILE_NAME))
                      .addPart(FormBodyPartBuilder.create("file", new ByteArrayBody(
                          sourceDocumentBytes(), ContentType.APPLICATION_PDF, CONVERTED_FILE_NAME))
                                   .setField(HttpHeaders.CONTENT_TYPE, "application/pdf").build()))
            .willRespondWith()
            .withBinaryData(getResponse(), "application/pdf")
            .status(HttpStatus.SC_OK)
            .toPact(V4Pact.class);
    }

    private static FormBodyPart textPart(String name, String value) {
        return FormBodyPartBuilder.create(name, new StringBody(value, ContentType.TEXT_PLAIN))
            .setField(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8")
            .build();
    }

    @AfterEach
    void cleanUpConvertedSourceFile() throws IOException {
        Files.deleteIfExists(Path.of(CONVERTED_FILE_NAME));
    }

    @Test
    @PactTestFor(pactMethod = "postCreateDocumentRequest")
    public void verifyCreateDocumentRequest() throws IOException {
        byte[] response = documentGeneratorService.generateDocmosisDocument(TEMPLATE_DATA, TEMPLATE, "pdf").getBytes();

        assertThat(
            response,
            is(equalTo(getResponse()))
        );
    }

    @Test
    @PactTestFor(pactMethod = "renderWordDocument")
    void verifyRenderWordDocument() throws IOException {
        byte[] response = documentGeneratorService.generateDocmosisDocument(TEMPLATE_DATA, TEMPLATE, "docx").getBytes();
        assertThat(response, is(equalTo(sourceDocumentBytes())));
    }

    @Test
    @PactTestFor(pactMethod = "postConvertDocumentRequest")
    public void verifyConvertDocumentRequest() throws IOException {
        when(documentManagementService.downloadDocument(AUTHORIZATION_TOKEN, DOCUMENT_URL))
            .thenReturn(sourceDocumentBytes());

        byte[] response = documentConversionService.convert(getSourceDocument(), 1712345678901234L, AUTHORIZATION_TOKEN);

        assertThat(
            response,
            is(equalTo(getResponse()))
        );
    }

    private V4Pact renderPact(PactDslWithProvider builder, String format, String contentType,
                                           byte[] example) throws IOException {
        return builder
            .uponReceiving("a request to render a " + format + " document")
            .path(ENDPOINT)
            .method(HttpMethod.POST.toString())
            .headers(HttpHeaders.CONTENT_TYPE, "application/json")
            .body(createJsonObject(Map.of("accessKey", "accessKey", "templateName", TEMPLATE.getTemplate(),
                                          "outputFormat", format, "outputName", "IGNORED", "data", TEMPLATE_DATA)))
            .willRespondWith()
            .withBinaryData(example, contentType)
            .status(HttpStatus.SC_OK)
            .toPact(V4Pact.class);
    }

    private static byte[] getResponse() throws IOException {
        return ResourceReader.readBytes("/TEST_DOCUMENT_1.pdf");
    }

    private static byte[] sourceDocumentBytes() throws IOException {
        return ResourceReader.readBytes("/docmosis-source.docx");
    }

    private Document getSourceDocument() {
        return new Document()
            .setDocumentUrl(DOCUMENT_URL)
            .setDocumentFileName(SOURCE_FILE_NAME);
    }

}

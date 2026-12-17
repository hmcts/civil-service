package uk.gov.hmcts.reform.civil.setup;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

public final class CamundaHighLevelDataSetupApp {

    private static final Logger logger = LoggerFactory.getLogger(CamundaHighLevelDataSetupApp.class);

    private CamundaHighLevelDataSetupApp() {
    }

    public static void main(String[] args) throws Exception {
        CamundaImportConfiguration configuration = CamundaImportConfiguration.fromEnvironment(
            System.getenv(),
            Path.of(".").toAbsolutePath().normalize()
        );

        logger.info(
            "Running Camunda high level data setup for {} against {}",
            args.length > 0 ? args[0] : "unspecified",
            configuration.getCamundaBaseUrl()
        );

        new CamundaDefinitionImporter(configuration).importDefinitions();
    }
}

package uk.gov.hmcts.reform.civil.cftlib;

import lombok.extern.slf4j.Slf4j;
import uk.gov.hmcts.rse.ccd.lib.api.CFTLib;
import uk.gov.hmcts.rse.ccd.lib.api.ListValue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import static uk.gov.hmcts.rse.ccd.lib.api.CaseFlag.category;
import static uk.gov.hmcts.rse.ccd.lib.api.CaseFlag.flag;
import static uk.gov.hmcts.rse.ccd.lib.api.ListValue.of;

/**
 * The reference data ExUI's hearing journeys and case flags read, which cftlib's refData feature serves. This service
 * reads its lists of values there too (RD_COMMONDATA_API_URL), such as the case types a hearing request's case
 * categories come from. Court venues and hearing channels come from civil-wiremock-mappings, as in civil's other
 * environments; the rest are the values these journeys need, as AAT has them. {@link CivilCftlibConfig} loads it.
 */
@Slf4j
final class CivilReferenceData {

    private static final String[] SERVICE_IDS = {
        CivilCftlibBoot.UNSPECIFIED_SERVICE_ID, CivilCftlibBoot.SPECIFIED_SERVICE_ID
    };

    private CivilReferenceData() {
    }

    static void load(CFTLib lib) throws IOException {
        Path files = Path.of(CivilCftlibConfig.requiredEnv("CIVIL_CFTLIB_WIREMOCK_DIR"), "__files");
        readMappingsFile(files, "location-ref-data-court-venues.json").ifPresent(lib::addCourtVenues);
        for (var channels : Map.of(CivilCftlibBoot.SPECIFIED_SERVICE_ID, "hearingChannelResponseAAA6.json",
            CivilCftlibBoot.UNSPECIFIED_SERVICE_ID, "hearingChannelResponse.json").entrySet()) {
            readMappingsFile(files, channels.getValue())
                .ifPresent(json -> lib.setCommonDataList(channels.getKey(), "HearingChannel", json));
        }

        for (String serviceId : SERVICE_IDS) {
            lib.setCommonDataList(serviceId, "caseType", caseTypes(serviceId));
            lib.setCaseFlags(serviceId,
                category("Case",
                    flag("CF0002", "Complex Case").relevantToHearings(),
                    flag("CF0007", "Urgent case").relevantToHearings(),
                    flag("OT0001", "Other").relevantToHearings().commentRequired()),
                category("Party",
                    flag("PF0002", "Vulnerable user").relevantToHearings(),
                    flag("PF0015", "Language Interpreter").relevantToHearings(),
                    category("Reasonable adjustment",
                        flag("RA0019", "Step free / wheelchair access").relevantToHearings(),
                        flag("RA0043", "Hearing loop").relevantToHearings()),
                    flag("OT0001", "Other").relevantToHearings().commentRequired()));
        }

        // The lists every service gets.
        lib.setCommonDataList(null, "HearingType",
            of("AAA7-TRI", "Trial", "Treial"),
            of("AAA7-DIS", "Disposal Hearing", "Gwrandawiad Gwaredu"),
            of("AAA7-DRH", "Dispute Resolution Hearing", "Gwrandawiad Datrys Anghydfod"));
        lib.setCommonDataList(null, "HearingPriority",
            of("Standard", "Standard", "Safonol"),
            of("Urgent", "Urgent", "Brys"));
        lib.setCommonDataList(null, "JudgeType",
            of("45", "District Judge", "Barnwr Rhanbarth"),
            of("44", "Circuit Judge", "Barnwr Cylchdaith"),
            of("60", "Deputy District Judge", "Dirprwy Farnwr Rhanbarth"));
        lib.setCommonDataList(null, "EntityRoleCode",
            of("CLAI", "Claimant", "Hawlydd"),
            of("DEFE", "Defendant", "Diffynnydd"),
            of("LGRP", "Legal Representative", "Cynrychiolydd Cyfreithiol"));
        lib.setCommonDataList(null, "Facilities",
            of("11", "Witness Room", "Ystafell Tystion"),
            of("12", "Video conference room", "Ystafell gynadledda fideo"),
            of("15", "Accessible toilet", "Toiled hygyrch"));
        lib.setCommonDataList(null, "NonStdDurationReasonCodes",
            of("complex", "Complex case", "Achos cymhleth"),
            of("interpreter", "Interpreter required", "Angen cyfieithydd"));
        lib.setCommonDataList(null, "ChangeReasons",
            of("judgereq", "Judge requested change"),
            of("partyreq", "Party requested change"),
            of("admin", "Administrative error"));
        lib.setCommonDataList(null, "CaseManagementCancellationReasons",
            of("withdraw", "Withdrawn", "Wedi'i dynnu'n ôl"),
            of("struck", "Struck out", "Wedi'i ddileu"),
            of("settled", "Settled", "Wedi setlo"),
            of("listprepreq", "Listing preparation requirements not met"),
            of("other", "Other", "Arall"));
        lib.setCommonDataList(null, "ActualCancellationReasonCodes",
            of("unwell", "Party unwell"),
            of("other", "Other"));
        lib.setCommonDataList(null, "ActualPartHeardReasonCodes",
            of("overrun", "Hearing overran"),
            of("other", "Other"));
    }

    // A civil-wiremock-mappings file, which a branch WIREMOCK_MAPPINGS_BRANCH names may not have. Without it the stack
    // still starts, and only ExUI's hearing journeys lack that data.
    private static Optional<String> readMappingsFile(Path files, String name) throws IOException {
        Path file = files.resolve(name);
        if (!Files.exists(file)) {
            log.warn("{} isn't in civil-wiremock-mappings, so ExUI's hearing journeys won't have its reference data",
                     file);
            return Optional.empty();
        }
        return Optional.of(Files.readString(file));
    }

    // Each track, with the one sub-type ExUI's hearing journeys need.
    private static ListValue[] caseTypes(String serviceId) {
        return new ListValue[] {
            track(serviceId, "SMALL_CLAIM", "Small Claims", "Hawliadau Bychain"),
            track(serviceId, "FAST_CLAIM", "Fast Track", "Llwybr Carlam"),
            track(serviceId, "INTERMEDIATE_CLAIM", "Intermediate Track", "Llwybr Canolradd"),
            track(serviceId, "MULTI_CLAIM", "Multi Track", "Llwybr Aml-drywydd")
        };
    }

    private static ListValue track(String serviceId, String track, String name, String welshName) {
        String key = serviceId + "-" + track;
        return of(key, name, welshName).withChildren("caseSubType", of(key, name, welshName));
    }
}

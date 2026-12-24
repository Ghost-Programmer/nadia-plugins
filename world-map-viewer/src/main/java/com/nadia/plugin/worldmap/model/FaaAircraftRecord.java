package com.nadia.plugin.worldmap.model;


import lombok.Getter;
import lombok.Setter;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.io.Serializable;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Data model representing an official aircraft registration record retrieved
 * from the
 * Federal Aviation Administration (FAA) Civil Aviation Registry.
 *
 * <p>
 * Stores comprehensive aircraft certification, airframe specifications,
 * powerplant details,
 * Mode S transponder identifiers, registration status, and registered owner
 * information parsed
 * from the FAA N-Number inquiry portal
 * ({@code https://registry.faa.gov/aircraftinquiry/Search/NNumberInquiry}).
 *
 * <p>
 * <b>Lifecycle &amp; Thread Safety:</b>
 * Instances of this record are safe for concurrent reads across background
 * flight tracking schedulers,
 * JavaFX WebView bridge callbacks, and in-memory caches once populated.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Getter
@Setter
public class FaaAircraftRecord implements Serializable {

    private static final long serialVersionUID = 1L;

    /** Default FAA N-Number inquiry portal URL. */
    public static final String DEFAULT_INQUIRY_URL = "https://registry.faa.gov/aircraftinquiry/Search/NNumberInquiry";

    @JsonProperty("nNumber")
    private String nNumber;

    @JsonProperty("serialNumber")
    private String serialNumber;

    @JsonProperty("status")
    private String status;

    @JsonProperty("manufacturer")
    private String manufacturer;

    @JsonProperty("model")
    private String model;

    @JsonProperty("typeAircraft")
    private String typeAircraft;

    @JsonProperty("typeEngine")
    private String typeEngine;

    @JsonProperty("mfrYear")
    private String mfrYear;

    @JsonProperty("modeSCodeHex")
    private String modeSCodeHex;

    @JsonProperty("modeSCodeOct")
    private String modeSCodeOct;

    @JsonProperty("certificateIssueDate")
    private String certificateIssueDate;

    @JsonProperty("expirationDate")
    private String expirationDate;

    @JsonProperty("typeRegistration")
    private String typeRegistration;

    @JsonProperty("ownerName")
    private String ownerName;

    @JsonProperty("ownerStreet")
    private String ownerStreet;

    @JsonProperty("ownerCity")
    private String ownerCity;

    @JsonProperty("ownerState")
    private String ownerState;

    @JsonProperty("ownerZip")
    private String ownerZip;

    @JsonProperty("ownerCountry")
    private String ownerCountry;

    @JsonProperty("airworthinessClassification")
    private String airworthinessClassification;

    @JsonProperty("engineModel")
    private String engineModel;

    @JsonProperty("recordFound")
    private boolean recordFound;

    @JsonProperty("inquiryUrl")
    private String inquiryUrl = DEFAULT_INQUIRY_URL;

    @JsonProperty("errorMessage")
    private String errorMessage;

    /**
     * Default no-argument constructor for deserialization and builder population.
     */
    public FaaAircraftRecord() {
        this.recordFound = false;
        this.inquiryUrl = DEFAULT_INQUIRY_URL;
    }

    /**
     * Creates a minimal or not-found record with the specified N-number and status
     * flag.
     *
     * @param nNumber     the tail registration number
     * @param recordFound whether an active or reserved registry record exists
     */
    public FaaAircraftRecord(String nNumber, boolean recordFound) {
        this.nNumber = nNumber;
        this.recordFound = recordFound;
        this.inquiryUrl = DEFAULT_INQUIRY_URL;
    }

    /**
     * Creates an error or fallback record with an explanatory error message.
     *
     * @param nNumber      the tail registration number
     * @param errorMessage human-readable error or explanation
     * @return populated error record
     */
    public static FaaAircraftRecord createErrorRecord(String nNumber, String errorMessage) {
        FaaAircraftRecord record = new FaaAircraftRecord(nNumber, false);
        record.setErrorMessage(errorMessage);
        return record;
    }

    /**
     * Converts this record into a structured key-value map suitable for JSON
     * serialization and map overlays.
     *
     * @return map of populated aircraft fields
     */
    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("nNumber", nNumber);
        map.put("serialNumber", serialNumber);
        map.put("status", status);
        map.put("manufacturer", manufacturer);
        map.put("model", model);
        map.put("typeAircraft", typeAircraft);
        map.put("typeEngine", typeEngine);
        map.put("mfrYear", mfrYear);
        map.put("modeSCodeHex", modeSCodeHex);
        map.put("modeSCodeOct", modeSCodeOct);
        map.put("certificateIssueDate", certificateIssueDate);
        map.put("expirationDate", expirationDate);
        map.put("typeRegistration", typeRegistration);
        map.put("ownerName", ownerName);
        map.put("ownerStreet", ownerStreet);
        map.put("ownerCity", ownerCity);
        map.put("ownerState", ownerState);
        map.put("ownerZip", ownerZip);
        map.put("ownerCountry", ownerCountry);
        map.put("airworthinessClassification", airworthinessClassification);
        map.put("engineModel", engineModel);
        map.put("recordFound", recordFound);
        map.put("inquiryUrl", inquiryUrl);
        map.put("errorMessage", errorMessage);
        return map;
    }
}

package com.prodetect.backend.auth;

import org.springframework.data.neo4j.core.schema.Id;
import org.springframework.data.neo4j.core.schema.Node;

import java.time.Instant;

@Node("Institution")
public class Institution {

    @Id
    private String id;
    private String name;
    private String institutionType;
    private String country;
    private String officialEmail;
    private String contactPerson;
    private String status;
    private Instant createdAt;
    private Instant updatedAt;

    public Institution() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getInstitutionType() { return institutionType; }
    public void setInstitutionType(String institutionType) {
        this.institutionType = institutionType;
    }
    public String getCountry() { return country; }
    public void setCountry(String country) { this.country = country; }
    public String getOfficialEmail() { return officialEmail; }
    public void setOfficialEmail(String officialEmail) {
        this.officialEmail = officialEmail;
    }
    public String getContactPerson() { return contactPerson; }
    public void setContactPerson(String contactPerson) {
        this.contactPerson = contactPerson;
    }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
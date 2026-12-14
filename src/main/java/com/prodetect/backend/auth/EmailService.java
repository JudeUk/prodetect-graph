package com.prodetect.backend.auth;

public interface EmailService {

    void sendInvitation(String email, String firstName, String invitationLink);

    void sendPasswordReset(String email, String firstName, String resetLink);
}
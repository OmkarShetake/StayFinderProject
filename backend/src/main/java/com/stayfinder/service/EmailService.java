package com.stayfinder.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

import java.io.UnsupportedEncodingException;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class EmailService {

    private static final String BREVO_API_URL = "https://api.brevo.com/v3/smtp/email";

    private final JavaMailSender mailSender;
    private final RestClient restClient = buildRestClient();

    @Value("${stayfinder.mail.from}")
    private String fromAddress;

    @Value("${stayfinder.mail.from-name:StayFinder}")
    private String fromName;

    @Value("${stayfinder.mail.enabled:true}")
    private boolean mailEnabled;

    @Value("${stayfinder.mail.provider:brevo}")
    private String mailProvider;

    @Value("${stayfinder.mail.brevo.api-key:}")
    private String brevoApiKey;

    private static RestClient buildRestClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(10000);
        return RestClient.builder()
                .requestFactory(factory)
                .build();
    }

    /* ── Generic send ────────────────────────────────────────────── */
    @Async
    public void send(String to, String subject, String htmlBody) {
        dispatch(to, subject, htmlBody);
    }

    private void dispatch(String to, String subject, String htmlBody) {
        if (!mailEnabled) {
            log.debug("Email disabled — skipping send to {}: {}", to, subject);
            return;
        }
        if ("brevo".equalsIgnoreCase(mailProvider)) {
            sendViaBrevo(to, subject, htmlBody);
        } else {
            sendViaSmtp(to, subject, htmlBody);
        }
    }

    private void sendViaBrevo(String to, String subject, String htmlBody) {
        if (brevoApiKey == null || brevoApiKey.isBlank()) {
            log.warn("BREVO_API_KEY is not configured — skipping email to {}: {}", to, subject);
            return;
        }
        try {
            Map<String, Object> payload = Map.of(
                    "sender", Map.of("name", fromName, "email", fromAddress),
                    "to", List.of(Map.of("email", to)),
                    "subject", subject,
                    "htmlContent", htmlBody
            );
            restClient.post()
                    .uri(BREVO_API_URL)
                    .header("api-key", brevoApiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();
            log.info("Email sent via Brevo to {}: {}", to, subject);
        } catch (RestClientResponseException e) {
            log.error("Brevo API error ({}) sending email to {}: {}",
                    e.getStatusCode(), to, e.getResponseBodyAsString());
        } catch (Exception e) {
            log.error("Failed to send email via Brevo to {}: {}", to, e.getMessage());
        }
    }

    private void sendViaSmtp(String to, String subject, String htmlBody) {
        try {
            MimeMessage msg     = mailSender.createMimeMessage();
            MimeMessageHelper h = new MimeMessageHelper(msg, true, "UTF-8");
            // Use InternetAddress to safely set display name + address
            h.setFrom(new InternetAddress(fromAddress, fromName, "UTF-8"));
            h.setTo(to);
            h.setSubject(subject);
            h.setText(htmlBody, true);
            mailSender.send(msg);
            log.info("Email sent via SMTP to {}: {}", to, subject);
        } catch (MailException | MessagingException | UnsupportedEncodingException e) {
            log.error("Failed to send email via SMTP to {}: {}", to, e.getMessage());
        }
    }

    /* ── Email Verification ──────────────────────────────────────── */
    @Async
    public void sendVerificationEmail(String to, String fullName, String verificationUrl) {
        String subject = "Verify your email — StayFinder";
        String body    = baseTemplate(
            "Welcome to StayFinder! 🏠",
            fullName,
            """
            <p>Thanks for signing up! Please verify your email address to get started.</p>
            <div style="text-align:center;margin:32px 0">
              <a href="%s" 
                 style="display:inline-block;background:#ff385c;color:white;
                        padding:14px 32px;border-radius:8px;text-decoration:none;
                        font-weight:600;font-size:15px">
                Verify Email Address
              </a>
            </div>
            <p style="font-size:13px;color:#717171">
              This link will expire in 24 hours. If you didn't create an account, 
              you can safely ignore this email.
            </p>
            <p style="font-size:12px;color:#aaa;margin-top:20px">
              Or copy and paste this link: <br>
              <span style="word-break:break-all">%s</span>
            </p>
            """.formatted(verificationUrl, verificationUrl)
        );
        dispatch(to, subject, body);
    }

    /* ── Booking Confirmed ───────────────────────────────────────── */
    @Async
    public void sendBookingConfirmed(String to, String guestName,
                                     String propertyTitle, String city,
                                     String checkIn, String checkOut,
                                     int nights, int guests,
                                     String totalAmount, String referenceId) {
        String subject = "Booking Confirmed — " + propertyTitle;
        String body    = baseTemplate(
            "Your booking is confirmed! 🎉",
            guestName,
            """
            <p>Great news! Your stay has been confirmed.</p>
            <table style="width:100%%;border-collapse:collapse;margin:20px 0">
              <tr><td style="padding:10px;border-bottom:1px solid #eee;color:#717171">Property</td>
                  <td style="padding:10px;border-bottom:1px solid #eee;font-weight:600">%s, %s</td></tr>
              <tr><td style="padding:10px;border-bottom:1px solid #eee;color:#717171">Check in</td>
                  <td style="padding:10px;border-bottom:1px solid #eee">%s</td></tr>
              <tr><td style="padding:10px;border-bottom:1px solid #eee;color:#717171">Check out</td>
                  <td style="padding:10px;border-bottom:1px solid #eee">%s</td></tr>
              <tr><td style="padding:10px;border-bottom:1px solid #eee;color:#717171">Duration</td>
                  <td style="padding:10px;border-bottom:1px solid #eee">%d night%s · %d guest%s</td></tr>
              <tr><td style="padding:10px;color:#717171">Total</td>
                  <td style="padding:10px;font-weight:700;color:#222">%s</td></tr>
            </table>
            <p style="font-size:13px;color:#717171">Reference: <strong>%s</strong></p>
            """.formatted(
                propertyTitle, city,
                checkIn, checkOut,
                nights, nights > 1 ? "s" : "",
                guests, guests > 1 ? "s" : "",
                totalAmount, referenceId
            )
        );
        dispatch(to, subject, body);
    }

    /* ── Booking Cancelled ───────────────────────────────────────── */
    @Async
    public void sendBookingCancelled(String to, String guestName,
                                     String propertyTitle, String referenceId) {
        String subject = "Booking Cancelled — " + propertyTitle;
        String body    = baseTemplate(
            "Booking Cancelled",
            guestName,
            """
            <p>Your booking for <strong>%s</strong> has been cancelled.</p>
            <p style="font-size:13px;color:#717171">Reference: <strong>%s</strong></p>
            <p style="color:#717171">If you didn't request this cancellation, please contact support.</p>
            """.formatted(propertyTitle, referenceId)
        );
        dispatch(to, subject, body);
    }

    /* ── Booking Modified ────────────────────────────────────────── */
    @Async
    public void sendBookingModified(String to, String guestName,
                                    String propertyTitle,
                                    String newCheckIn, String newCheckOut,
                                    String newTotal, String referenceId) {
        String subject = "Booking Updated — " + propertyTitle;
        String body    = baseTemplate(
            "Your dates have been updated 📅",
            guestName,
            """
            <p>Your booking for <strong>%s</strong> has been updated.</p>
            <table style="width:100%%;border-collapse:collapse;margin:20px 0">
              <tr><td style="padding:10px;border-bottom:1px solid #eee;color:#717171">New check in</td>
                  <td style="padding:10px;border-bottom:1px solid #eee;font-weight:600">%s</td></tr>
              <tr><td style="padding:10px;border-bottom:1px solid #eee;color:#717171">New check out</td>
                  <td style="padding:10px;border-bottom:1px solid #eee;font-weight:600">%s</td></tr>
              <tr><td style="padding:10px;color:#717171">New total</td>
                  <td style="padding:10px;font-weight:700;color:#222">%s</td></tr>
            </table>
            <p style="font-size:13px;color:#717171">Reference: <strong>%s</strong></p>
            """.formatted(propertyTitle, newCheckIn, newCheckOut, newTotal, referenceId)
        );
        dispatch(to, subject, body);
    }

    /* ── Property Approved ───────────────────────────────────────── */
    @Async
    public void sendPropertyApproved(String to, String hostName, String propertyTitle) {
        String subject = "Your listing is live! 🎉";
        String body    = baseTemplate(
            "Listing Approved!",
            hostName,
            """
            <p>Great news! Your property <strong>%s</strong> has been approved
               and is now live on StayFinder.</p>
            <p>Guests can now find and book your property.</p>
            """.formatted(propertyTitle)
        );
        dispatch(to, subject, body);
    }

    /* ── Property Rejected ───────────────────────────────────────── */
    @Async
    public void sendPropertyRejected(String to, String hostName, String propertyTitle) {
        String subject = "Listing Update Required — " + propertyTitle;
        String body    = baseTemplate(
            "Listing Needs Attention",
            hostName,
            """
            <p>Your property <strong>%s</strong> was not approved at this time.</p>
            <p>Please review our listing guidelines and resubmit with the required updates.</p>
            """.formatted(propertyTitle)
        );
        dispatch(to, subject, body);
    }

    /* ── New Review ──────────────────────────────────────────────── */
    @Async
    public void sendNewReview(String to, String hostName,
                               String propertyTitle, String guestName,
                               String rating) {
        String subject = "New review for " + propertyTitle;
        String body    = baseTemplate(
            "You have a new review ⭐",
            hostName,
            """
            <p><strong>%s</strong> left a <strong>%s-star</strong> review
               for <strong>%s</strong>.</p>
            <p>Log in to StayFinder to read the full review.</p>
            """.formatted(guestName, rating, propertyTitle)
        );
        dispatch(to, subject, body);
    }

    /* ── Welcome Email ───────────────────────────────────────────── */
    @Async
    public void sendWelcome(String to, String fullName) {
        String subject = "Welcome to StayFinder! 🏠";
        String body    = baseTemplate(
            "Welcome to StayFinder!",
            fullName,
            """
            <p>We're thrilled to have you on board.</p>
            <p>Start exploring thousands of unique stays across India —
               from beachside villas to mountain retreats.</p>
            <p>Happy travels! 🌍</p>
            """
        );
        dispatch(to, subject, body);
    }

    /* ── HTML Base Template ──────────────────────────────────────── */
    private String baseTemplate(String heading, String recipientName, String content) {
        return """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="UTF-8">
              <meta name="viewport" content="width=device-width,initial-scale=1">
            </head>
            <body style="margin:0;padding:0;background:#f7f7f7;font-family:-apple-system,
                         BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif">
              <table width="100%%" cellpadding="0" cellspacing="0"
                     style="background:#f7f7f7;padding:40px 0">
                <tr><td align="center">
                  <table width="600" cellpadding="0" cellspacing="0"
                         style="background:#ffffff;border-radius:12px;
                                overflow:hidden;box-shadow:0 2px 8px rgba(0,0,0,.08)">

                    <!-- Header -->
                    <tr>
                      <td style="background:#ff385c;padding:28px 40px">
                        <span style="color:white;font-size:22px;font-weight:700;
                                     letter-spacing:-0.5px">stayfinder</span>
                      </td>
                    </tr>

                    <!-- Body -->
                    <tr>
                      <td style="padding:40px">
                        <h2 style="margin:0 0 8px;font-size:24px;color:#222">%s</h2>
                        <p style="margin:0 0 24px;color:#717171;font-size:15px">
                          Hi %s,
                        </p>
                        <div style="color:#222;font-size:15px;line-height:1.6">
                          %s
                        </div>
                      </td>
                    </tr>

                    <!-- Footer -->
                    <tr>
                      <td style="background:#f7f7f7;padding:24px 40px;
                                 border-top:1px solid #eee">
                        <p style="margin:0;font-size:12px;color:#aaa;text-align:center">
                          © 2026 StayFinder. This email was sent to you as a registered user.
                        </p>
                      </td>
                    </tr>

                  </table>
                </td></tr>
              </table>
            </body>
            </html>
            """.formatted(heading, recipientName, content);
    }
}

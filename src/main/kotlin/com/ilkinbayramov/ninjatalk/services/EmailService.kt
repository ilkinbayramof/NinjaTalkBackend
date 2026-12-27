package com.ilkinbayramov.ninjatalk.services

import org.apache.commons.mail.DefaultAuthenticator
import org.apache.commons.mail.HtmlEmail

object EmailService {
    // Credentials come from the environment. They used to be hard-coded here, which leaked the
    // Gmail app password through the public repository - never put them back in source.
    private val smtpHost = System.getenv("SMTP_HOST") ?: "smtp.gmail.com"
    private val smtpPort = System.getenv("SMTP_PORT")?.toIntOrNull() ?: 465
    private val smtpUsername = System.getenv("SMTP_USERNAME")
    private val smtpPassword = System.getenv("SMTP_PASSWORD")
    private val fromName = System.getenv("SMTP_FROM_NAME") ?: "Psst Support"
    // The address recipients see. With Gmail the username *is* the address, but a relay like
    // Resend authenticates with a literal user name ("resend"), so the sender has to be given
    // separately - and it must be on a domain that is verified with the relay.
    private val fromEmail = System.getenv("SMTP_FROM_EMAIL")?.takeIf { it.isNotBlank() } ?: smtpUsername

    fun sendPasswordResetEmail(toEmail: String, resetLink: String) {
        println("=====================================================")
        println("TEST İÇİN ŞİFRE SIFIRLAMA LİNKİ:")
        println(resetLink)
        println("=====================================================")

        if (smtpUsername.isNullOrBlank() || smtpPassword.isNullOrBlank()) {
            println(
                    "⚠️  EMAIL: SMTP_USERNAME / SMTP_PASSWORD not set - reset e-mail not sent. " +
                            "Use the link printed above when developing locally."
            )
            return
        }

        try {
            val email = HtmlEmail()
            email.hostName = smtpHost
            email.setSmtpPort(smtpPort)
            email.setAuthenticator(DefaultAuthenticator(smtpUsername, smtpPassword))
            email.isSSLOnConnect = true
            // With SSL-on-connect commons-email ignores setSmtpPort and uses the SSL port, which
            // defaults to 465. Hetzner blocks 465 outbound, so the port has to be set here too.
            email.setSslSmtpPort(smtpPort.toString())
            email.setFrom(fromEmail, fromName)
            email.subject = "Psst - Reset Password"
            val htmlMsg = """
                <html>
                    <body>
                        <h2>Reset Password</h2>
                        <p>Click the link below to reset your password:</p>
                        <br/>
                        <a href="$resetLink">Reset My Password</a>
                        <br/><br/>
                        <p>If you didn't request this, please ignore this email.</p>
                    </body>
                </html>
            """.trimIndent()
            
            email.setHtmlMsg(htmlMsg)
            email.addTo(toEmail)
            
            email.send()
            println("Şifre sıfırlama e-postası başarıyla gönderildi: ${toEmail}")
        } catch (e: Exception) {
            println("E-posta gönderilirken hata oluştu: ${e.message}")
            e.printStackTrace()
        }
    }
}

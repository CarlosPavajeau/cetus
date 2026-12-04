package com.cantte.cetus.worker.support;

import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * The Resend SDK's requests and responses, which its own Jackson mapper writes and reads by reflection. In the
 * native binary an unregistered request serializes to null (ResendMapper swallows the error) and OkHttp rejects
 * the POST, so no email or contact-list call would leave the worker.
 */
@RegisterForReflection(
        classNames = {
            "com.resend.services.emails.model.CreateEmailOptions",
            "com.resend.services.emails.model.Attachment",
            "com.resend.services.emails.model.Tag",
            "com.resend.services.emails.model.Template",
            "com.resend.services.emails.model.CreateEmailResponse",
            "com.resend.services.contacts.model.AddContactToSegmentOptions",
            "com.resend.services.contacts.model.AddContactToSegmentResponseSuccess",
            "com.resend.services.contacts.model.CreateContactOptions",
            "com.resend.services.contacts.model.CreateContactResponseSuccess",
            "com.resend.services.contacts.model.BaseContact",
            "com.resend.services.contacts.model.GetContactResponseSuccess",
            "com.resend.services.contacts.model.Contact",
            "com.resend.services.segments.model.ListSegmentsResponseSuccess",
            "com.resend.services.segments.model.Segment",
            "com.resend.services.segments.model.BaseSegment",
            "com.resend.services.segments.model.CreateSegmentOptions",
            "com.resend.services.segments.model.CreateSegmentResponseSuccess"
        })
final class ResendModels {

    private ResendModels() {}
}

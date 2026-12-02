"""Bar owners: a user's application to own a bar, and the ownership an operator grants (spec 3.11).

Ownership is a user-to-bar relationship, not a user type. The tables follow docs/schema_draft.dbml;
the CHECK constraints and unique indexes below are the rules of docs/schema_guide.md 5.3 to 5.5.
"""

from datetime import date, datetime
from enum import Enum
from uuid import UUID, uuid4

from sqlalchemy import (
    CHAR,
    Boolean,
    CheckConstraint,
    Date,
    DateTime,
    Enum as SQLAlchemyEnum,
    ForeignKey,
    Index,
    LargeBinary,
    SmallInteger,
    String,
    UniqueConstraint,
    func,
    text,
)
from sqlalchemy.orm import Mapped, mapped_column
from sqlalchemy.types import Uuid

from app.core.business_number_crypto import get_business_number_cipher
from app.db.base import Base


class OwnerApplicationType(str, Enum):
    EXISTING_BAR = "existing_bar"
    NEW_BAR = "new_bar"


class OwnerApplicationStatus(str, Enum):
    PENDING = "pending"
    APPROVED = "approved"
    REJECTED = "rejected"
    CANCELED = "canceled"


class BusinessVerificationResult(str, Enum):
    MATCHED = "matched"
    NOT_MATCHED = "not_matched"
    UNAVAILABLE = "unavailable"


class BusinessStatus(str, Enum):
    ACTIVE = "active"
    SUSPENDED = "suspended"
    CLOSED = "closed"


def _pg_enum(enum_class: type[Enum], name: str) -> SQLAlchemyEnum:
    """Store enum values (not member names), like the other models."""
    return SQLAlchemyEnum(enum_class, name=name, values_callable=lambda enum: [member.value for member in enum])


class BarOwnerApplication(Base):
    """A user's request to own an existing bar, or to register a new bar and own it."""

    __tablename__ = "bar_owner_applications"
    __table_args__ = (
        # existing_bar names a bar and proposes nothing; new_bar proposes a bar and gets bar_id only on approval.
        CheckConstraint(
            "(application_type = 'existing_bar' AND bar_id IS NOT NULL AND proposed_bar_name IS NULL"
            " AND proposed_address IS NULL AND proposed_phone IS NULL)"
            " OR (application_type = 'new_bar' AND proposed_bar_name IS NOT NULL AND proposed_address IS NOT NULL"
            " AND (bar_id IS NOT NULL) = (status = 'approved'))",
            name="ck_bar_owner_applications_type_fields",
        ),
        # The lookup value is an HMAC-SHA256 (app/core/business_number_crypto.py).
        CheckConstraint(
            "octet_length(business_registration_number_hmac) = 32",
            name="ck_bar_owner_applications_business_registration_number_hmac",
        ),
        CheckConstraint(
            "(application_type = 'new_bar') = (proposed_phone_public IS NOT NULL)",
            name="ck_bar_owner_applications_proposed_phone_public",
        ),
        CheckConstraint(
            "(rejection_reason IS NOT NULL) = (status = 'rejected')",
            name="ck_bar_owner_applications_rejection_reason",
        ),
        CheckConstraint(
            "(reviewed_by_user_id IS NOT NULL AND reviewed_at IS NOT NULL) = (status IN ('approved', 'rejected'))"
            " AND (reviewed_by_user_id IS NULL) = (reviewed_at IS NULL)",
            name="ck_bar_owner_applications_review",
        ),
        CheckConstraint(
            "business_status IS NULL OR business_verification_result = 'matched'",
            name="ck_bar_owner_applications_business_status",
        ),
        # The cover photo is all three columns or none, and only a pending new_bar application has one:
        # approval moves it to bar_photos, rejection and cancellation delete it.
        CheckConstraint(
            "(cover_photo_storage_key IS NULL) = (cover_photo_thumbnail_storage_key IS NULL)"
            " AND (cover_photo_storage_key IS NULL) = (cover_photo_sha256 IS NULL)",
            name="ck_bar_owner_applications_cover_photo_complete",
        ),
        CheckConstraint(
            "cover_photo_storage_key IS NULL OR (application_type = 'new_bar' AND status = 'pending')",
            name="ck_bar_owner_applications_cover_photo_pending_new_bar",
        ),
        Index("ix_bar_owner_applications_status_created_at", "status", "created_at"),
        Index("ix_bar_owner_applications_applicant_user_id_created_at", "applicant_user_id", "created_at"),
        Index("ix_bar_owner_applications_bar_id", "bar_id"),
        # Finds the applications that share a business number.
        Index("ix_bar_owner_applications_business_registration_number_hmac", "business_registration_number_hmac"),
        # One pending application per user and bar, or per user and business number for new bars (compared
        # by its lookup value); enforced here too so concurrent submissions cannot both pass the service check.
        Index(
            "uq_bar_owner_applications_pending_existing_bar",
            "applicant_user_id",
            "bar_id",
            unique=True,
            postgresql_where=text("status = 'pending' AND application_type = 'existing_bar'"),
        ),
        Index(
            "uq_bar_owner_applications_pending_new_bar",
            "applicant_user_id",
            "business_registration_number_hmac",
            unique=True,
            postgresql_where=text("status = 'pending' AND application_type = 'new_bar'"),
        ),
    )

    id: Mapped[UUID] = mapped_column(Uuid(as_uuid=True), primary_key=True, default=uuid4)
    applicant_user_id: Mapped[UUID] = mapped_column(Uuid(as_uuid=True), ForeignKey("users.id"), nullable=False)
    application_type: Mapped[OwnerApplicationType] = mapped_column(
        _pg_enum(OwnerApplicationType, "owner_application_type"), nullable=False
    )
    bar_id: Mapped[UUID | None] = mapped_column(Uuid(as_uuid=True), ForeignKey("bars.id"), nullable=True)
    proposed_bar_name: Mapped[str | None] = mapped_column(String(150), nullable=True)
    proposed_address: Mapped[str | None] = mapped_column(String(500), nullable=True)
    proposed_phone: Mapped[str | None] = mapped_column(String(30), nullable=True)
    # new_bar only: whether customers see proposed_phone, copied to bars.phone_public on approval (spec 3.11.2).
    proposed_phone_public: Mapped[bool | None] = mapped_column(Boolean, nullable=True)
    # The business registration number is stored only encrypted, with a lookup value to compare it by;
    # read and set it through `business_registration_number` below.
    business_registration_number_ciphertext: Mapped[bytes] = mapped_column(LargeBinary, nullable=False)
    business_registration_number_hmac: Mapped[bytes] = mapped_column(LargeBinary, nullable=False)
    representative_name: Mapped[str] = mapped_column(String(100), nullable=False)
    opening_date: Mapped[date] = mapped_column(Date, nullable=False)
    business_verification_result: Mapped[BusinessVerificationResult] = mapped_column(
        _pg_enum(BusinessVerificationResult, "business_verification_result"), nullable=False
    )
    business_status: Mapped[BusinessStatus | None] = mapped_column(
        _pg_enum(BusinessStatus, "business_status"), nullable=True
    )
    # When the stored result was obtained; a failed operator recheck changes neither (spec 3.11.13).
    business_checked_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    contact_phone: Mapped[str] = mapped_column(String(30), nullable=False)
    # Consent to show contact_phone to customers while the bar has no phone (spec 3.9): given when applying,
    # changed after approval through PATCH /api/bars/{barId} (3.7).
    contact_phone_public: Mapped[bool] = mapped_column(
        Boolean, nullable=False, default=False, server_default=text("false")
    )
    applicant_note: Mapped[str | None] = mapped_column(String(500), nullable=True)
    # The re-encoded cover photo of a new_bar application and its thumbnail (spec 3.11.17).
    cover_photo_storage_key: Mapped[str | None] = mapped_column(String(500), nullable=True)
    cover_photo_thumbnail_storage_key: Mapped[str | None] = mapped_column(String(500), nullable=True)
    # Of the uploaded bytes; becomes bar_photos.content_sha256 on approval.
    cover_photo_sha256: Mapped[str | None] = mapped_column(CHAR(64), nullable=True)
    status: Mapped[OwnerApplicationStatus] = mapped_column(
        _pg_enum(OwnerApplicationStatus, "owner_application_status"),
        nullable=False,
        default=OwnerApplicationStatus.PENDING,
        server_default=text("'pending'"),
    )
    reviewed_by_user_id: Mapped[UUID | None] = mapped_column(
        Uuid(as_uuid=True), ForeignKey("users.id"), nullable=True
    )
    reviewed_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    rejection_reason: Mapped[str | None] = mapped_column(String(500), nullable=True)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        nullable=False,
        server_default=func.now(),
        onupdate=func.now(),
    )

    @property
    def business_registration_number(self) -> str:
        """The 10-digit number, decrypted."""
        return get_business_number_cipher().decrypt(self.business_registration_number_ciphertext)

    @business_registration_number.setter
    def business_registration_number(self, number: str) -> None:
        cipher = get_business_number_cipher()
        self.business_registration_number_ciphertext = cipher.encrypt(number)
        self.business_registration_number_hmac = cipher.lookup(number)


class BarOwner(Base):
    """An approved owner of a bar. The row with revoked_at null is the bar's current owner.

    revoked_by_user_id is who ended the ownership: an operator, or the owner themselves (API spec 3.11.10)."""

    __tablename__ = "bar_owners"
    __table_args__ = (
        CheckConstraint(
            "(revoked_at IS NULL) = (revoked_by_user_id IS NULL)",
            name="ck_bar_owners_revoked",
        ),
        CheckConstraint("NOT ended_by_closure OR revoked_at IS NOT NULL", name="ck_bar_owners_ended_by_closure"),
        CheckConstraint(
            "closure_card_hidden_at IS NULL OR ended_by_closure", name="ck_bar_owners_closure_card_hidden"
        ),
        # At most one current owner per bar; also serves lookups by bar.
        Index(
            "uq_bar_owners_current_bar_id",
            "bar_id",
            unique=True,
            postgresql_where=text("revoked_at IS NULL"),
        ),
        Index("ix_bar_owners_user_id", "user_id"),
    )

    id: Mapped[UUID] = mapped_column(Uuid(as_uuid=True), primary_key=True, default=uuid4)
    bar_id: Mapped[UUID] = mapped_column(Uuid(as_uuid=True), ForeignKey("bars.id"), nullable=False)
    user_id: Mapped[UUID] = mapped_column(Uuid(as_uuid=True), ForeignKey("users.id"), nullable=False)
    application_id: Mapped[UUID] = mapped_column(
        Uuid(as_uuid=True), ForeignKey("bar_owner_applications.id"), nullable=False, unique=True
    )
    # When the application was approved.
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    revoked_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    revoked_by_user_id: Mapped[UUID | None] = mapped_column(
        Uuid(as_uuid=True), ForeignKey("users.id"), nullable=True
    )
    # The bar was closed (spec 3.21.1): revoked_at is then the bar's closed_at, the same value, which is how
    # the former owner's closed-bar card (3.21.3) is found.
    ended_by_closure: Mapped[bool] = mapped_column(
        Boolean, nullable=False, default=False, server_default=text("false")
    )
    closure_card_hidden_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)


class BarOwnerApplicationMenuImage(Base):
    """A menu photo attached to a pending application. Stores the object-storage key, never the bytes.

    Approving the application turns the photos into the first menu import's images, which point to the
    same storage keys; rejecting or canceling it deletes the rows and the files.
    """

    __tablename__ = "bar_owner_application_menu_images"
    __table_args__ = (
        UniqueConstraint("application_id", "image_order", name="uq_bar_owner_application_menu_images_image_order"),
    )

    id: Mapped[UUID] = mapped_column(Uuid(as_uuid=True), primary_key=True, default=uuid4)
    application_id: Mapped[UUID] = mapped_column(
        Uuid(as_uuid=True), ForeignKey("bar_owner_applications.id"), nullable=False
    )
    storage_key: Mapped[str] = mapped_column(String(500), nullable=False)
    original_filename: Mapped[str | None] = mapped_column(String(255), nullable=True)
    image_order: Mapped[int] = mapped_column(SmallInteger, nullable=False)
    # Lets the import created on approval compute its request fingerprint without reading the files.
    content_sha256: Mapped[str] = mapped_column(CHAR(64), nullable=False)
    uploaded_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )

"""An owner's request to change their bar's name, address, location or phone, which an operator approves (spec 3.20).

The table follows docs/schema_draft.dbml; the CHECK constraints and the partial unique index are the rules
of docs/schema_guide.md 5.9.
"""

from datetime import datetime
from decimal import Decimal
from enum import Enum
from uuid import UUID, uuid4

from sqlalchemy import (
    Boolean,
    CheckConstraint,
    DateTime,
    Enum as SQLAlchemyEnum,
    ForeignKey,
    Index,
    Numeric,
    String,
    func,
    text,
)
from sqlalchemy.orm import Mapped, mapped_column
from sqlalchemy.types import Uuid

from app.db.base import Base


class BarChangeRequestStatus(str, Enum):
    PENDING = "pending"
    APPROVED = "approved"
    REJECTED = "rejected"
    CANCELED = "canceled"


class BarChangeRequest(Base):
    """The requested values are only those that differ from the bar's when the request was made; a column
    left null is not requested, except the phone, which `phone_requested` marks so a removal can be asked for.
    A new address always comes with the coordinates of that address."""

    __tablename__ = "bar_change_requests"
    __table_args__ = (
        CheckConstraint(
            "name IS NOT NULL OR latitude IS NOT NULL OR phone_requested", name="ck_bar_change_requests_something"
        ),
        CheckConstraint("phone_requested OR phone IS NULL", name="ck_bar_change_requests_phone"),
        CheckConstraint(
            "dismissed_at IS NULL OR status IN ('rejected', 'canceled')", name="ck_bar_change_requests_dismissed"
        ),
        CheckConstraint(
            "(latitude IS NULL) = (longitude IS NULL)", name="ck_bar_change_requests_coordinates_together"
        ),
        CheckConstraint(
            "address IS NULL OR latitude IS NOT NULL", name="ck_bar_change_requests_address_with_coordinates"
        ),
        CheckConstraint("latitude BETWEEN -90 AND 90", name="ck_bar_change_requests_latitude_range"),
        CheckConstraint("longitude BETWEEN -180 AND 180", name="ck_bar_change_requests_longitude_range"),
        CheckConstraint(
            "(rejection_reason IS NOT NULL) = (status = 'rejected')", name="ck_bar_change_requests_rejection_reason"
        ),
        CheckConstraint(
            "(reviewed_at IS NOT NULL) = (status IN ('approved', 'rejected'))"
            " AND (reviewed_by_user_id IS NULL) = (reviewed_at IS NULL)",
            name="ck_bar_change_requests_review",
        ),
        CheckConstraint(
            "(canceled_at IS NOT NULL) = (status = 'canceled')"
            " AND (canceled_by_user_id IS NULL) = (canceled_at IS NULL)",
            name="ck_bar_change_requests_cancel",
        ),
        # One pending request per bar. Requests are made under the bar row lock, so this is a backstop.
        Index(
            "uq_bar_change_requests_pending_bar_id",
            "bar_id",
            unique=True,
            postgresql_where=text("status = 'pending'"),
        ),
        Index("ix_bar_change_requests_status_created_at", "status", "created_at"),
        Index("ix_bar_change_requests_bar_id_created_at", "bar_id", "created_at"),
    )

    id: Mapped[UUID] = mapped_column(Uuid(as_uuid=True), primary_key=True, default=uuid4)
    bar_id: Mapped[UUID] = mapped_column(Uuid(as_uuid=True), ForeignKey("bars.id"), nullable=False)
    requested_by_user_id: Mapped[UUID] = mapped_column(Uuid(as_uuid=True), ForeignKey("users.id"), nullable=False)
    name: Mapped[str | None] = mapped_column(String(150), nullable=True)
    address: Mapped[str | None] = mapped_column(String(500), nullable=True)
    latitude: Mapped[Decimal | None] = mapped_column(Numeric(9, 6), nullable=True)
    longitude: Mapped[Decimal | None] = mapped_column(Numeric(9, 6), nullable=True)
    # Whether the phone is part of the request; `phone` null with it set asks to remove the bar's phone.
    phone_requested: Mapped[bool] = mapped_column(Boolean, nullable=False, default=False, server_default=text("false"))
    phone: Mapped[str | None] = mapped_column(String(30), nullable=True)
    status: Mapped[BarChangeRequestStatus] = mapped_column(
        SQLAlchemyEnum(
            BarChangeRequestStatus,
            name="bar_change_request_status",
            values_callable=lambda enum: [member.value for member in enum],
        ),
        nullable=False,
        default=BarChangeRequestStatus.PENDING,
        server_default=text("'pending'"),
    )
    rejection_reason: Mapped[str | None] = mapped_column(String(500), nullable=True)
    reviewed_by_user_id: Mapped[UUID | None] = mapped_column(
        Uuid(as_uuid=True), ForeignKey("users.id"), nullable=True
    )
    reviewed_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    # The owner who canceled their request, or whoever ended the ownership (spec 3.11.10), which cancels it.
    canceled_by_user_id: Mapped[UUID | None] = mapped_column(
        Uuid(as_uuid=True), ForeignKey("users.id"), nullable=True
    )
    canceled_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    # When the requester hid it from their screens (spec 3.20.9); only a rejected or canceled request.
    dismissed_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )

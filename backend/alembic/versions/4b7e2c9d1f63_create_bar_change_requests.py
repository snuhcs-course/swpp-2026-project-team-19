"""create bar change requests

Revision ID: 4b7e2c9d1f63
Revises: 8e2b5d7f4a19
Create Date: 2026-12-01 12:00:00.000000

API spec 3.7 and 3.20; schema guide 4.24 and 5.9.

- bar_change_requests: an owner's request to change their bar's name, address or coordinates, which takes
  effect only when an operator approves it. Only the requested values are stored (the others are null); a
  new address always comes with its coordinates. At most one pending request per bar.

No existing row changes. The downgrade drops the table and its enum type, with every request in it.
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa
from sqlalchemy.dialects import postgresql


revision: str = '4b7e2c9d1f63'
down_revision: Union[str, None] = '8e2b5d7f4a19'
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None

STATUSES = ("pending", "approved", "rejected", "canceled")


def upgrade() -> None:
    status = postgresql.ENUM(*STATUSES, name="bar_change_request_status")
    status.create(op.get_bind())
    op.create_table(
        "bar_change_requests",
        sa.Column("id", sa.Uuid(), nullable=False),
        sa.Column("bar_id", sa.Uuid(), nullable=False),
        sa.Column("requested_by_user_id", sa.Uuid(), nullable=False),
        sa.Column("name", sa.String(length=150), nullable=True),
        sa.Column("address", sa.String(length=500), nullable=True),
        sa.Column("latitude", sa.Numeric(precision=9, scale=6), nullable=True),
        sa.Column("longitude", sa.Numeric(precision=9, scale=6), nullable=True),
        sa.Column(
            "status",
            postgresql.ENUM(*STATUSES, name="bar_change_request_status", create_type=False),
            server_default=sa.text("'pending'"),
            nullable=False,
        ),
        sa.Column("rejection_reason", sa.String(length=500), nullable=True),
        sa.Column("reviewed_by_user_id", sa.Uuid(), nullable=True),
        sa.Column("reviewed_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("canceled_by_user_id", sa.Uuid(), nullable=True),
        sa.Column("canceled_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), server_default=sa.text("now()"), nullable=False),
        sa.CheckConstraint("name IS NOT NULL OR latitude IS NOT NULL", name="ck_bar_change_requests_something"),
        sa.CheckConstraint(
            "(latitude IS NULL) = (longitude IS NULL)", name="ck_bar_change_requests_coordinates_together"
        ),
        sa.CheckConstraint(
            "address IS NULL OR latitude IS NOT NULL", name="ck_bar_change_requests_address_with_coordinates"
        ),
        sa.CheckConstraint("latitude BETWEEN -90 AND 90", name="ck_bar_change_requests_latitude_range"),
        sa.CheckConstraint("longitude BETWEEN -180 AND 180", name="ck_bar_change_requests_longitude_range"),
        sa.CheckConstraint(
            "(rejection_reason IS NOT NULL) = (status = 'rejected')", name="ck_bar_change_requests_rejection_reason"
        ),
        sa.CheckConstraint(
            "(reviewed_at IS NOT NULL) = (status IN ('approved', 'rejected'))"
            " AND (reviewed_by_user_id IS NULL) = (reviewed_at IS NULL)",
            name="ck_bar_change_requests_review",
        ),
        sa.CheckConstraint(
            "(canceled_at IS NOT NULL) = (status = 'canceled')"
            " AND (canceled_by_user_id IS NULL) = (canceled_at IS NULL)",
            name="ck_bar_change_requests_cancel",
        ),
        sa.ForeignKeyConstraint(["bar_id"], ["bars.id"]),
        sa.ForeignKeyConstraint(["requested_by_user_id"], ["users.id"]),
        sa.ForeignKeyConstraint(["reviewed_by_user_id"], ["users.id"]),
        sa.ForeignKeyConstraint(["canceled_by_user_id"], ["users.id"]),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index(
        "uq_bar_change_requests_pending_bar_id",
        "bar_change_requests",
        ["bar_id"],
        unique=True,
        postgresql_where=sa.text("status = 'pending'"),
    )
    op.create_index("ix_bar_change_requests_status_created_at", "bar_change_requests", ["status", "created_at"])
    op.create_index("ix_bar_change_requests_bar_id_created_at", "bar_change_requests", ["bar_id", "created_at"])


def downgrade() -> None:
    op.drop_index("ix_bar_change_requests_bar_id_created_at", table_name="bar_change_requests")
    op.drop_index("ix_bar_change_requests_status_created_at", table_name="bar_change_requests")
    op.drop_index("uq_bar_change_requests_pending_bar_id", table_name="bar_change_requests")
    op.drop_table("bar_change_requests")
    postgresql.ENUM(name="bar_change_request_status").drop(op.get_bind())

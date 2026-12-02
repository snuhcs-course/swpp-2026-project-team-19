"""add bar closure, and the phone and dismissal of bar change requests

Revision ID: 7c4e1a9b3d52
Revises: 4b7e2c9d1f63
Create Date: 2026-12-02 12:00:00.000000

API spec 2.3, 3.20, 3.21; schema guide 4.2, 5.2, 5.4, 5.9.

- bar_status gets `closed`; bars get closed_at and closed_by_user_id, set exactly while the bar is closed.
  The check compares the status as text, since a migration cannot use an enum value it adds.
- bar_owners: ended_by_closure (the ownership ended because the bar was closed) and closure_card_hidden_at
  (the former owner hid the closed-bar card).
- bar_change_requests: phone_requested and phone (a null phone with phone_requested asks to remove it), and
  dismissed_at (the requester hid a rejected or canceled request).

Existing rows stay valid: no bar is closed, no ownership ended by a closure, no request asks for the phone or
is dismissed. The downgrade turns closed bars into inactive ones, drops the columns and creates bar_status again
without `closed`.
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = '7c4e1a9b3d52'
down_revision: Union[str, None] = '4b7e2c9d1f63'
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None

OLD_STATUSES = ("active", "inactive")


def upgrade() -> None:
    # Allowed in a transaction since PostgreSQL 12; the value is not used in this migration.
    op.execute("ALTER TYPE bar_status ADD VALUE 'closed'")
    op.add_column("bars", sa.Column("closed_at", sa.DateTime(timezone=True), nullable=True))
    op.add_column("bars", sa.Column("closed_by_user_id", sa.Uuid(), nullable=True))
    op.create_foreign_key("bars_closed_by_user_id_fkey", "bars", "users", ["closed_by_user_id"], ["id"])
    op.create_check_constraint(
        "ck_bars_closed",
        "bars",
        "(closed_at IS NOT NULL) = (status::text = 'closed') AND (closed_by_user_id IS NULL) = (closed_at IS NULL)",
    )

    op.add_column(
        "bar_owners",
        sa.Column("ended_by_closure", sa.Boolean(), server_default=sa.text("false"), nullable=False),
    )
    op.add_column("bar_owners", sa.Column("closure_card_hidden_at", sa.DateTime(timezone=True), nullable=True))
    op.create_check_constraint(
        "ck_bar_owners_ended_by_closure", "bar_owners", "NOT ended_by_closure OR revoked_at IS NOT NULL"
    )
    op.create_check_constraint(
        "ck_bar_owners_closure_card_hidden", "bar_owners", "closure_card_hidden_at IS NULL OR ended_by_closure"
    )

    op.add_column(
        "bar_change_requests",
        sa.Column("phone_requested", sa.Boolean(), server_default=sa.text("false"), nullable=False),
    )
    op.add_column("bar_change_requests", sa.Column("phone", sa.String(length=30), nullable=True))
    op.add_column("bar_change_requests", sa.Column("dismissed_at", sa.DateTime(timezone=True), nullable=True))
    op.drop_constraint("ck_bar_change_requests_something", "bar_change_requests", type_="check")
    op.create_check_constraint(
        "ck_bar_change_requests_something",
        "bar_change_requests",
        "name IS NOT NULL OR latitude IS NOT NULL OR phone_requested",
    )
    op.create_check_constraint("ck_bar_change_requests_phone", "bar_change_requests", "phone_requested OR phone IS NULL")
    op.create_check_constraint(
        "ck_bar_change_requests_dismissed",
        "bar_change_requests",
        "dismissed_at IS NULL OR status IN ('rejected', 'canceled')",
    )


def downgrade() -> None:
    # A request for the phone alone would break the old check, so those go first.
    op.execute("DELETE FROM bar_change_requests WHERE name IS NULL AND latitude IS NULL")
    op.drop_constraint("ck_bar_change_requests_dismissed", "bar_change_requests", type_="check")
    op.drop_constraint("ck_bar_change_requests_phone", "bar_change_requests", type_="check")
    op.drop_constraint("ck_bar_change_requests_something", "bar_change_requests", type_="check")
    op.create_check_constraint(
        "ck_bar_change_requests_something", "bar_change_requests", "name IS NOT NULL OR latitude IS NOT NULL"
    )
    op.drop_column("bar_change_requests", "dismissed_at")
    op.drop_column("bar_change_requests", "phone")
    op.drop_column("bar_change_requests", "phone_requested")

    op.drop_constraint("ck_bar_owners_closure_card_hidden", "bar_owners", type_="check")
    op.drop_constraint("ck_bar_owners_ended_by_closure", "bar_owners", type_="check")
    op.drop_column("bar_owners", "closure_card_hidden_at")
    op.drop_column("bar_owners", "ended_by_closure")

    op.drop_constraint("ck_bars_closed", "bars", type_="check")
    # PostgreSQL cannot drop an enum value, so the type is created again without it. Closed bars become
    # inactive: both keep the bar out of customer search.
    op.execute("UPDATE bars SET status = 'inactive' WHERE status = 'closed'")
    op.drop_constraint("bars_closed_by_user_id_fkey", "bars", type_="foreignkey")
    op.drop_column("bars", "closed_by_user_id")
    op.drop_column("bars", "closed_at")
    op.execute("ALTER TYPE bar_status RENAME TO bar_status_old")
    op.execute(f"CREATE TYPE bar_status AS ENUM ({', '.join(repr(value) for value in OLD_STATUSES)})")
    op.execute("ALTER TABLE bars ALTER COLUMN status DROP DEFAULT")
    op.execute("ALTER TABLE bars ALTER COLUMN status TYPE bar_status USING status::text::bar_status")
    op.execute("ALTER TABLE bars ALTER COLUMN status SET DEFAULT 'active'")
    op.execute("DROP TYPE bar_status_old")

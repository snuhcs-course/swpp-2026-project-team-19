"""add whether customers see the bar's own phone

Revision ID: 8e2b5d7f4a19
Revises: 3a8f2d6c1e97
Create Date: 2026-11-29 12:00:00.000000

API spec 3.6, 3.7, 3.9, 3.11.2; schema guide (bars, bar_owner_applications).

- bars.phone_public: whether customers see `phone`. While false they see no phone, not the owner's
  contact phone instead. Existing bars get true, so what customers see does not change.
- bar_owner_applications.proposed_phone_public: the applicant's choice for the phone of a new_bar
  application (`proposedBar.phonePublic`), copied to the bar on approval. Null exactly for existing_bar,
  which proposes no phone; existing new_bar applications get true, the default when it is not sent.

The downgrade drops both columns and the check.
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = '8e2b5d7f4a19'
down_revision: Union[str, None] = '3a8f2d6c1e97'
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.add_column("bars", sa.Column("phone_public", sa.Boolean(), nullable=False, server_default=sa.text("true")))
    op.add_column("bar_owner_applications", sa.Column("proposed_phone_public", sa.Boolean(), nullable=True))
    op.execute("UPDATE bar_owner_applications SET proposed_phone_public = true WHERE application_type = 'new_bar'")
    op.create_check_constraint(
        "ck_bar_owner_applications_proposed_phone_public",
        "bar_owner_applications",
        "(application_type = 'new_bar') = (proposed_phone_public IS NOT NULL)",
    )


def downgrade() -> None:
    op.drop_constraint("ck_bar_owner_applications_proposed_phone_public", "bar_owner_applications", type_="check")
    op.drop_column("bar_owner_applications", "proposed_phone_public")
    op.drop_column("bars", "phone_public")

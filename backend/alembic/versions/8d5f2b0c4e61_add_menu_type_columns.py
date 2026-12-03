"""add the menu type of non-whisky lines and menu items

Revision ID: 8d5f2b0c4e61
Revises: 7c4e1a9b3d52
Create Date: 2026-12-03 12:00:00.000000

API spec 2.3, 3.9, 5.4; schema guide 6.4, 7.1.

- bar_menu_items: menu_category (spirit, beer, wine, sake, cocktail, food), menu_subtype (brandy, gin, rum,
  vodka, tequila, other; only with spirit) and glass (only with cocktail). Null when not known, and for
  whisky items, whose category is whisky by their kind.
- extracted_items: extracted_menu_category, extracted_menu_subtype and extracted_glass, what the AI said a
  non-whisky product line is.

Text columns with checks, not PostgreSQL enums, so a value can be added later without ALTER TYPE. Existing
rows stay valid with nulls: an existing non-whisky item reads as `unknown` until a review or an edit says
what it is.
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = '8d5f2b0c4e61'
down_revision: Union[str, None] = '7c4e1a9b3d52'
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None

CATEGORIES = ("spirit", "beer", "wine", "sake", "cocktail", "food")
SUBTYPES = ("brandy", "gin", "rum", "vodka", "tequila", "other")
GLASSES = ("rock", "highball", "martini", "coupe", "margarita", "mule", "wine", "tiki")
TABLES = (("bar_menu_items", ""), ("extracted_items", "extracted_"))


def _one_of(column: str, values: tuple[str, ...]) -> str:
    return f"{column} IS NULL OR {column} IN ({', '.join(repr(v) for v in values)})"


def upgrade() -> None:
    for table, prefix in TABLES:
        category, subtype, glass = f"{prefix}menu_category", f"{prefix}menu_subtype", f"{prefix}glass"
        for column in (category, subtype, glass):
            op.add_column(table, sa.Column(column, sa.String(length=16), nullable=True))
        op.create_check_constraint(
            f"ck_{table}_{category}",
            table,
            f"({_one_of(category, CATEGORIES)}) AND ({category} IS NULL OR {prefix}kind IS NOT DISTINCT FROM 'other')",
        )
        op.create_check_constraint(
            f"ck_{table}_{subtype}",
            table,
            f"({_one_of(subtype, SUBTYPES)}) AND (({category} IS NOT DISTINCT FROM 'spirit') = ({subtype} IS NOT NULL))",
        )
        op.create_check_constraint(
            f"ck_{table}_{glass}",
            table,
            f"({_one_of(glass, GLASSES)}) AND ({glass} IS NULL OR {category} = 'cocktail')",
        )


def downgrade() -> None:
    for table, prefix in TABLES:
        category, subtype, glass = f"{prefix}menu_category", f"{prefix}menu_subtype", f"{prefix}glass"
        for column in (glass, subtype, category):
            op.drop_constraint(f"ck_{table}_{column}", table, type_="check")
        for column in (glass, subtype, category):
            op.drop_column(table, column)

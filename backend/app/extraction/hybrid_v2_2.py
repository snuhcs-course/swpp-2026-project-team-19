"""The answer of hybrid prompt v2.2 (I5 category experiments, ai/runs/2026-12-02_i5_category_experiments).

Prompt v2.2 reads the same lines as v2.1 and says more about each: a category of eight values
instead of four, a subtype, and for a cocktail its base and glass. One call, no second
classification pass and no brand dictionary over the answer: that is the configuration the
experiments measured (report section 1, "B1").

The class names are part of the request (they are the titles in the response schema), so they
are the ones the evaluation sent (ai/eval/i5_category_run.py imports them from here).

The server keeps `whisky` lines on the path of prompt v2 and every other category as a
non-whisky line (hybrid_v2.convert_output), so the stored kind is still whisky or other.
`category`, `subtype` and `glass` of the non-whisky lines are kept in the run's raw_output
(`otherItems`); `base` and `base_source` stay only in `rawOutput`, since the cocktail base is not
shown (2026-12-03 decision).
"""

from typing import Literal, Optional

from pydantic import BaseModel

from app.extraction.hybrid import HybridItem

PROMPT_VERSION = "hybrid-v2.2"

Category = Literal["whisky", "spirit", "beer", "wine", "sake", "cocktail", "food", "unknown"]
Subtype = Literal["whisky", "brandy", "cocktail", "beer", "wine", "sake", "gin", "rum", "vodka", "tequila", "food", "other"]
Base = Literal["whisky", "brandy", "gin", "rum", "vodka", "tequila", "liqueur", "wine", "sake", "beer", "soju", "other"]
Glass = Literal["rock", "highball", "martini", "coupe", "margarita", "mule", "wine", "tiki"]


class HybridItemV22(HybridItem):
    category: Category
    subtype: Subtype
    base: Optional[Base]
    base_source: Optional[Literal["written", "inferred"]]
    glass: Optional[Glass]


class ExtractionV22(BaseModel):
    items: list[HybridItemV22]

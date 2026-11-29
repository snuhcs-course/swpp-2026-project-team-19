"""Owner applications (API spec, section 3.11): the requests of applying, approving and rejecting,
and the `OwnerApplication` response every application API returns.

The request is one of two shapes picked by `applicationType`; a field of the other shape is
rejected (`EXTRA_FORBIDDEN`), e.g. `proposedBar` on an `existing_bar` application.
"""

import re
from datetime import date
from typing import Annotated, Literal
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field, StrictBool, field_validator
from pydantic_core import PydanticCustomError

from app.core.business_number import normalize_business_number
from app.core.errors import register_union_tags
from app.schemas.common import UtcDateTime

DATE_TEXT = re.compile(r"[0-9]{4}-[0-9]{2}-[0-9]{2}")

ApplicationType = Literal["existing_bar", "new_bar"]
ApplicationStatus = Literal["pending", "approved", "rejected", "canceled"]
VerificationResult = Literal["matched", "not_matched", "unavailable"]
BusinessStatusValue = Literal["active", "suspended", "closed"]


class _Strict(BaseModel):
    # Values are stored as sent, so surrounding spaces are dropped; a blank value then fails min_length.
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)


class ProposedBarInput(_Strict):
    name: str = Field(min_length=1, max_length=150)
    address: str = Field(min_length=1, max_length=500)
    phone: str | None = Field(default=None, max_length=30)
    phonePublic: StrictBool = Field(
        default=True,
        description="Whether customers see `phone` once the bar is approved; false shows them no phone, not "
        "`contactPhone` instead. Applied to the new bar on approval and changed later with `phonePublic` of "
        "PATCH /api/bars/{barId}",
    )


class BusinessFieldsInput(_Strict):
    """The three values the NTS check compares; alone, the body of the check before applying (spec 3.11.16)."""

    businessRegistrationNumber: str = Field(
        description="10 digits; hyphens and spaces are removed. The last digit must be the NTS check digit"
    )
    representativeName: str = Field(min_length=1, max_length=100, description="As on the certificate")
    openingDate: date = Field(description="`YYYY-MM-DD`, as on the certificate; not after today (KST)")

    @field_validator("businessRegistrationNumber")
    @classmethod
    def _business_number(cls, value: str) -> str:
        digits = normalize_business_number(value)
        if digits is None:
            raise PydanticCustomError("invalid_business_number", "사업자등록번호를 확인해 주세요.")
        return digits

    @field_validator("openingDate", mode="before")
    @classmethod
    def _date_text(cls, value: object) -> object:
        # Only `YYYY-MM-DD` text: Pydantic would otherwise read a number as a Unix timestamp and accept
        # a midnight datetime such as "2020-03-02T00:00:00". A day that does not exist still fails below.
        if not isinstance(value, str):
            raise PydanticCustomError("date_type", "Input should be a valid date in YYYY-MM-DD format")
        if not DATE_TEXT.fullmatch(value):
            raise PydanticCustomError("date_from_datetime_parsing", "Input should be a valid date in YYYY-MM-DD format")
        return value


class _ApplicationInput(BusinessFieldsInput):
    contactPhone: str = Field(min_length=1, max_length=30, description="For the operator to reach the applicant")
    contactPhonePublic: StrictBool = Field(
        default=False,
        description="Consent to show `contactPhone` to customers while the bar has no phone (spec 3.9). "
        "Changed after approval with `ownerContactPhonePublic` of PATCH /api/bars/{barId}",
    )
    applicantNote: str | None = Field(default=None, max_length=500, description="Blank is stored as null")

    @field_validator("applicantNote")
    @classmethod
    def _blank_note(cls, value: str | None) -> str | None:
        return value or None


class ExistingBarApplicationInput(_ApplicationInput):
    applicationType: Literal["existing_bar"]
    # Not a UUID type: a malformed id is 404 BAR_NOT_FOUND (spec 3.11.2), not a validation error.
    barId: str = Field(description="An active bar, found with GET /api/search/bar-names")


class NewBarApplicationInput(_ApplicationInput):
    applicationType: Literal["new_bar"]
    proposedBar: ProposedBarInput


class BarInput(_Strict):
    """A bar's details as an operator confirms them; the field rules of spec 3.5, 3.7 and 3.11.7."""

    name: str = Field(min_length=1, max_length=150)
    address: str = Field(min_length=1, max_length=500, description="Display address with floor or unit")
    latitude: float = Field(ge=-90, le=90, description="Stored to 6 decimal places")
    longitude: float = Field(ge=-180, le=180, description="Stored to 6 decimal places")
    phone: str | None = Field(default=None, max_length=30, description="Blank is stored as null")

    @field_validator("phone")
    @classmethod
    def _blank_phone(cls, value: str | None) -> str | None:
        return value or None


class ApproveInput(_Strict):
    bar: BarInput | None = Field(
        default=None, description="new_bar only: the confirmed bar, prefilled from `proposedBar` with coordinates added"
    )


class RejectInput(_Strict):
    reason: str = Field(max_length=500, description="Shown to the applicant as it is")

    @field_validator("reason")
    @classmethod
    def _not_blank(cls, value: str) -> str:
        if not value:
            raise PydanticCustomError("blank", "거절 사유를 입력해 주세요.")
        return value


# The route declares the discriminator on Body(): FastAPI drops one set inside an Annotated union here.
OwnerApplicationInput = ExistingBarApplicationInput | NewBarApplicationInput
register_union_tags("existing_bar", "new_bar")


class Applicant(BaseModel):
    userId: UUID
    email: str | None
    displayName: str | None


class ApplicationBar(BaseModel):
    barId: UUID
    name: str
    address: str


class ProposedBar(BaseModel):
    name: str
    address: str
    phone: str | None
    phonePublic: bool = Field(description="Whether customers will see `phone`; applied to the bar on approval")


class BusinessVerification(BaseModel):
    result: VerificationResult
    checkedAt: UtcDateTime = Field(description="When `result` was obtained")


class ApplicationMenuPhoto(BaseModel):
    imageOrder: int = Field(description="1-based display order")
    imageUrl: str = Field(description="Short-lived signed URL; fetch the application again when it expires")
    imageUrlExpiresAt: UtcDateTime | None = Field(description="Null when the URL does not expire (local storage)")


class ApplicationCoverPhoto(BaseModel):
    imageUrl: str = Field(description="Short-lived signed URL of the re-encoded photo")
    thumbnailUrl: str = Field(description="Short-lived signed URL of its thumbnail")
    imageUrlExpiresAt: UtcDateTime | None = Field(
        description="When both URLs expire; null when they do not (local storage)"
    )


class SharedNumberApplication(BaseModel):
    applicationId: UUID
    status: Literal["pending", "approved"]
    applicationType: ApplicationType
    barName: str = Field(description="The bar's name, or the proposed name of a new_bar application not approved yet")
    sameApplicant: bool = Field(description="Whether the same user made it")


class SharedNumberDetails(BaseModel):
    applications: list[SharedNumberApplication] = Field(description="Newest first")


class BusinessNumberSharedWarning(BaseModel):
    """Other pending or approved applications, of any user and either type, give the same business number.
    Only a warning: a business registered for several shops (사업자 단위 과세) shares one number."""

    code: Literal["BUSINESS_NUMBER_SHARED"]
    message: str = Field(description="Korean text to show as is")
    details: SharedNumberDetails


class NoDetails(BaseModel):
    """`details` of a warning that has nothing more to say: `{}`."""


class BusinessNumberUnreadableWarning(BaseModel):
    """The stored business number cannot be decrypted with the server's keys (a lost key, or a damaged row).
    `businessRegistrationNumber` is null, and the NTS recheck answers `500 BUSINESS_NUMBER_UNREADABLE`."""

    code: Literal["BUSINESS_NUMBER_UNREADABLE"]
    message: str = Field(description="Korean text to show as is")
    details: NoDetails


# One shape per `code`; more warnings are added to this union. Clients show `message` for a code they do not know.
ApplicationWarning = Annotated[
    BusinessNumberUnreadableWarning | BusinessNumberSharedWarning, Field(discriminator="code")
]


class OwnerApplicationResponse(BaseModel):
    applicationId: UUID
    applicationType: ApplicationType
    status: ApplicationStatus
    applicant: Applicant
    bar: ApplicationBar | None = Field(
        description="existing_bar: the claimed bar. new_bar: the bar its approval created; null before that"
    )
    proposedBar: ProposedBar | None = Field(description="new_bar only")
    businessRegistrationNumber: str | None = Field(
        description="10 digits without hyphens. Null only when the stored number cannot be decrypted (a lost "
        "key or a damaged row); operators then get the warning BUSINESS_NUMBER_UNREADABLE"
    )
    representativeName: str
    openingDate: date
    businessStatus: BusinessStatusValue | None = Field(
        description="From the latest NTS check; null unless it matched and NTS gave a status"
    )
    businessVerification: BusinessVerification | None = Field(
        description="Operators only; null for the applicant"
    )
    warnings: list[ApplicationWarning] | None = Field(
        description="What an operator should check before approving; empty when nothing. Operators only, null "
        "for the applicant, so an applicant cannot learn whether someone else gave the same number"
    )
    contactPhone: str
    contactPhonePublic: bool = Field(
        description="Whether the applicant agreed to show `contactPhone` to customers while the bar has no phone"
    )
    applicantNote: str | None
    menuPhotos: list[ApplicationMenuPhoto] = Field(
        description="Menu photos in order (spec 3.11.15); empty when none were uploaded or after rejection or cancel"
    )
    coverPhoto: ApplicationCoverPhoto | None = Field(
        description="The bar's cover photo of a pending new_bar application (spec 3.11.17); null otherwise. "
        "Approval moves it to the new bar's photos"
    )
    rejectionReason: str | None = Field(description="Only when rejected")
    reviewedAt: UtcDateTime | None = Field(description="When approved or rejected")
    createdAt: UtcDateTime
    updatedAt: UtcDateTime


class BusinessCheckResponse(BaseModel):
    result: VerificationResult = Field(
        description="`matched`, `not_matched`, or `unavailable` when NTS could not be asked; nothing else is told"
    )


class OwnerApplicationListResponse(BaseModel):
    items: list[OwnerApplicationResponse] = Field(description="Newest first")


class OwnerApplicationPage(BaseModel):
    items: list[OwnerApplicationResponse] = Field(
        description="Oldest first for `status=pending` (processing order), newest first otherwise"
    )
    nextCursor: str | None = Field(description="Pass as `cursor` with the same filters; null on the last page")

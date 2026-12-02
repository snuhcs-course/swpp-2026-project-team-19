"""Bar change requests (API spec 3.20): an owner asks to change the bar's name, address or coordinates, and
the change takes effect when an operator approves it."""

from typing import Literal
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field, field_validator
from pydantic_core import PydanticCustomError

from app.schemas.bar import BarStatusValue
from app.schemas.common import Latitude, Longitude, UtcDateTime

BarChangeRequestStatusValue = Literal["pending", "approved", "rejected", "canceled"]


class BarChangeRequestInput(BaseModel):
    """The field rules are those of `PATCH /api/bars/{barId}` (3.7); which fields must come together is
    checked by the service, with the same codes."""

    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)

    name: str | None = Field(default=None, min_length=1, max_length=150)
    address: str | None = Field(
        default=None, min_length=1, max_length=500, description="Send `latitude` and `longitude` with it"
    )
    latitude: float | None = Field(default=None, ge=-90, le=90, description="Sent together with `longitude`")
    longitude: float | None = Field(default=None, ge=-180, le=180, description="Sent together with `latitude`")
    phone: str | None = Field(
        default=None,
        max_length=30,
        description="The new bar phone; null or blank asks to remove it. Left out, the phone is not requested",
    )

    @field_validator("name", "address", "latitude", "longitude")
    @classmethod
    def _not_null(cls, value: object) -> object:
        # Runs only for a value that was sent: a field left out keeps its default without validation.
        if value is None:
            raise PydanticCustomError("null_not_allowed", "이 항목은 비울 수 없습니다.")
        return value

    @field_validator("phone")
    @classmethod
    def _blank_to_null(cls, value: str | None) -> str | None:
        return value or None


class BarChangeRejectInput(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)

    reason: str = Field(max_length=500, description="Shown to the owner as it is")

    @field_validator("reason")
    @classmethod
    def _not_blank(cls, value: str) -> str:
        if not value:
            raise PydanticCustomError("blank", "반려 사유를 입력해 주세요.")
        return value


class RequestedBarValues(BaseModel):
    name: str | None = Field(description="The requested name; null when the name is not part of the request")
    address: str | None = Field(description="The requested address; null when it is not part of the request")
    latitude: float | None = Field(
        description="The requested coordinates; null when they are not part of the request. Always set with a "
        "requested `address`"
    )
    longitude: float | None = Field(description="Set exactly when `latitude` is")
    phone: str | None = Field(description="The requested new phone; null when the phone is not requested or is to be removed")
    phoneRemoved: bool = Field(
        description="Whether the request removes the bar's phone. With `phone` null and this false, the phone is "
        "not part of the request"
    )


class CurrentBarValues(BaseModel):
    name: str
    address: str
    latitude: Latitude
    longitude: Longitude
    phone: str | None = Field(description="The bar's phone now, also while hidden from customers; null when none")
    status: BarStatusValue


class ChangeRequester(BaseModel):
    userId: UUID
    email: str | None
    displayName: str | None


class BarChangeRequestResponse(BaseModel):
    changeRequestId: UUID
    barId: UUID
    status: BarChangeRequestStatusValue
    requested: RequestedBarValues = Field(
        description="Only the values that differed from the bar's when the request was made"
    )
    current: CurrentBarValues = Field(description="The bar's values now, to compare with `requested`")
    requestedBy: ChangeRequester = Field(description="The owner who made the request")
    rejectionReason: str | None = Field(description="Set exactly when `status` is `rejected`")
    reviewedAt: UtcDateTime | None = Field(description="When an operator approved or rejected it")
    canceledAt: UtcDateTime | None = Field(
        description="When the owner canceled it, or the ownership ended and canceled it"
    )
    dismissedAt: UtcDateTime | None = Field(
        description="When the requester hid it (spec 3.20.9); owners never get hidden requests, so only operators "
        "see a value"
    )
    createdAt: UtcDateTime


class BarChangeRequestListResponse(BaseModel):
    items: list[BarChangeRequestResponse] = Field(description="Newest first")


class BarChangeRequestPage(BaseModel):
    items: list[BarChangeRequestResponse] = Field(
        description="Oldest first for `status=pending` (processing order), newest first otherwise"
    )
    nextCursor: str | None = Field(description="Pass as `cursor` with the same filters; null on the last page")

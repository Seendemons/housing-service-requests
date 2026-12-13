"""Список, карточка и черновики заявок жителя для Android."""

from contextlib import ExitStack
from dataclasses import replace
from datetime import UTC, datetime
from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException, Request, Response
from pydantic import BaseModel, Field
from starlette.datastructures import FormData

from app import attachments, drafts, geocoding, workflow
from app.errors import Conflict, InvalidInput
from app.map_addresses import MAP_ADDRESSES
from app.models import AICheckStatus, RequestStatus, Role, ServiceRequest, User
from app.requests import (
    MAX_ID,
    get_own_draft,
    get_request,
    list_requests,
    request_history,
)
from app.web.access import DB, RequestID, require_account
from app.web.attachments import (
    attachment_form,
    attachment_response,
    download_resources,
    form_upload,
)

router = APIRouter(prefix="/api/resident/requests")


class DraftPayload(BaseModel):
    location: str
    description: str
    map_address_id: str | None = None
    address_token: str = ""

    def to_input(
        self, request: Request, draft: ServiceRequest | None = None
    ) -> drafts.DraftInput:
        # Пропущенный дом при PUT сохраняет прежний выбор. Пустая строка снимает его.
        if self.map_address_id is None and draft is not None:
            return replace(
                drafts.DraftInput.from_draft(draft),
                location=self.location,
                description=self.description,
            )
        found = None
        if self.map_address_id == geocoding.FOUND_ADDRESS_ID:
            found = geocoding.read_address(
                self.address_token, request.headers["X-CSRF-Token"]
            )
        return drafts.DraftInput(
            self.location, self.description, self.map_address_id, found
        )


class Submission(BaseModel):
    mode: workflow.SubmissionMode


class Coordinates(BaseModel):
    latitude: float = Field(ge=-90, le=90)
    longitude: float = Field(ge=-180, le=180)


class DraftUpdate(DraftPayload):
    text_revision: int = Field(strict=True, ge=0, le=MAX_ID)


class RequestSummary(BaseModel):
    id: int
    status: RequestStatus
    display_location: str


class RequestList(BaseModel):
    requests: list[RequestSummary]


class ExecutorInfo(BaseModel):
    name: str
    specialization: str | None


class AttachmentInfo(BaseModel):
    id: int
    filename: str
    media_type: str


class HistoryEntry(BaseModel):
    created_at: datetime
    actor: str
    previous_status: RequestStatus | None
    new_status: RequestStatus
    comment: str | None


class RequestDetail(RequestSummary):
    location: str
    map_address: str | None
    map_address_id: str | None
    latitude: float | None
    longitude: float | None
    ai_check_status: AICheckStatus | None
    ai_questions: list[str]
    text_revision: int
    description: str
    created_at: datetime
    executor: ExecutorInfo | None
    attachments: list[AttachmentInfo]
    closing_comment: str | None
    history: list[HistoryEntry]


def as_utc(value: datetime) -> datetime:
    if value.tzinfo is None:
        return value.replace(tzinfo=UTC)
    return value.astimezone(UTC)


def resident(request: Request, response: Response, db: DB) -> User:
    response.headers["Cache-Control"] = "no-store"
    token = request.headers.get("X-CSRF-Token", "")
    return require_account(
        request, db, Role.RESIDENT, csrf_token=token, redirect=False
    ).user


def build_detail(db: DB, item: ServiceRequest) -> RequestDetail:
    return RequestDetail(
        id=item.id,
        status=item.status,
        display_location=item.display_location,
        location=item.location,
        map_address=item.map_address,
        map_address_id=item.map_address_id,
        latitude=item.latitude,
        longitude=item.longitude,
        ai_check_status=item.ai_check_status,
        ai_questions=item.ai_questions or [],
        text_revision=item.text_revision,
        description=item.description,
        created_at=as_utc(item.created_at),
        executor=ExecutorInfo.model_validate(item.executor, from_attributes=True)
        if item.executor
        else None,
        attachments=[
            AttachmentInfo.model_validate(file, from_attributes=True)
            for file in item.attachments
        ],
        closing_comment=item.closing_comment
        if item.status == RequestStatus.CLOSED
        else None,
        history=[
            HistoryEntry(
                created_at=as_utc(entry.created_at),
                actor=entry.actor.login,
                previous_status=entry.previous_status,
                new_status=entry.new_status,
                comment=entry.comment,
            )
            for entry in request_history(db, item)
        ],
    )


@router.get("")
def requests_list(request: Request, response: Response, db: DB) -> RequestList:
    user = resident(request, response, db)
    return RequestList(
        requests=[
            RequestSummary.model_validate(item, from_attributes=True)
            for item in list_requests(db, user)
        ]
    )


@router.post("")
def create_draft(
    request: Request,
    response: Response,
    db: DB,
    payload: DraftPayload,
) -> RequestDetail:
    user = resident(request, response, db)
    try:
        request_id = drafts.create_draft(db, user, payload.to_input(request))
    except InvalidInput as exc:
        raise HTTPException(422, detail=exc.errors) from exc
    return build_detail(db, get_request(db, user, request_id))


@router.get("/addresses")
def addresses(request: Request, response: Response, db: DB):
    resident(request, response, db)
    return {
        "houses": [
            {
                "id": key,
                "address": house.address,
                "latitude": house.latitude,
                "longitude": house.longitude,
            }
            for key, house in MAP_ADDRESSES.items()
        ]
    }


@router.post("/address-lookup")
def lookup_address(request: Request, response: Response, db: DB, point: Coordinates):
    resident(request, response, db)
    db.rollback()
    try:
        house = geocoding.nearest_house(point.latitude, point.longitude)
    except geocoding.GeocodingError:
        raise HTTPException(503, detail="Поиск адреса недоступен") from None
    if house is None:
        return {"house": None}
    return {
        "house": {
            "id": geocoding.FOUND_ADDRESS_ID,
            **house.model_dump(),
            "token": geocoding.sign_address(house, request.headers["X-CSRF-Token"]),
        }
    }


@router.get("/{request_id}")
def request_detail(
    request: Request, response: Response, db: DB, request_id: RequestID
) -> RequestDetail:
    user = resident(request, response, db)
    return build_detail(db, get_request(db, user, request_id))


@router.put("/{request_id}")
def update_draft(
    request: Request,
    response: Response,
    db: DB,
    request_id: RequestID,
    payload: DraftUpdate,
) -> RequestDetail:
    user = resident(request, response, db)
    draft = get_own_draft(db, user, request_id)
    # Устаревшие уточнения нельзя проверять относительно другого дома.
    if payload.text_revision != draft.text_revision:
        raise Conflict("Черновик уже изменён. Ваши правки не сохранены.")
    data = payload.to_input(request, draft)
    try:
        drafts.edit_draft(db, user, request_id, data, payload.text_revision)
    except InvalidInput as exc:
        raise HTTPException(422, detail=exc.errors) from exc
    return build_detail(db, get_request(db, user, request_id))


@router.post("/{request_id}/check-ai")
def check_ai(
    request: Request, response: Response, db: DB, request_id: RequestID
) -> RequestDetail:
    user = resident(request, response, db)
    drafts.check_draft_ai(db, user, request_id, request.app.state.settings)
    return build_detail(db, get_request(db, user, request_id))


@router.post("/{request_id}/submit")
def submit(
    request: Request,
    response: Response,
    db: DB,
    request_id: RequestID,
    payload: Submission,
) -> RequestDetail:
    user = resident(request, response, db)
    workflow.submit_request(db, user, request_id, payload.mode)
    return build_detail(db, get_request(db, user, request_id))


@router.post("/{request_id}/delete", status_code=204)
def delete_draft(
    request: Request, response: Response, db: DB, request_id: RequestID
) -> None:
    user = resident(request, response, db)
    drafts.delete_draft(
        db, user, request_id, request.app.state.settings.attachments_dir
    )


@router.post("/{request_id}/attachments")
def upload_attachment(
    request: Request,
    response: Response,
    db: DB,
    request_id: RequestID,
    form: Annotated[FormData, Depends(attachment_form)],
) -> RequestDetail:
    user = resident(request, response, db)
    try:
        attachments.add_attachment(
            db,
            user,
            request_id,
            request.app.state.settings.attachments_dir,
            form_upload(form),
        )
    except attachments.AttachmentError as exc:
        raise HTTPException(422, detail=str(exc)) from exc
    return build_detail(db, get_request(db, user, request_id))


@router.post("/{request_id}/attachments/{attachment_id}/delete")
def delete_attachment(
    request: Request,
    response: Response,
    db: DB,
    request_id: RequestID,
    attachment_id: RequestID,
) -> RequestDetail:
    user = resident(request, response, db)
    attachments.delete_attachment(
        db, user, request_id, attachment_id, request.app.state.settings.attachments_dir
    )
    return build_detail(db, get_request(db, user, request_id))


@router.get("/{request_id}/attachments/{attachment_id}")
def download_attachment(
    request: Request,
    response: Response,
    db: DB,
    request_id: RequestID,
    attachment_id: RequestID,
    resources: Annotated[ExitStack, Depends(download_resources)],
):
    user = resident(request, response, db)
    item = attachments.get_download(db, user, request_id, attachment_id)
    return attachment_response(
        request.app.state.settings.attachments_dir, item, resources
    )

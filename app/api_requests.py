"""Список, карточка и черновики заявок жителя для Android."""

from dataclasses import replace
from datetime import UTC, datetime

from fastapi import APIRouter, HTTPException, Request, Response
from pydantic import BaseModel, Field

from app import drafts
from app.errors import Conflict, InvalidInput
from app.models import RequestStatus, Role, ServiceRequest, User
from app.requests import (
    MAX_ID,
    get_own_draft,
    get_request,
    list_requests,
    request_history,
)
from app.web.access import DB, RequestID, require_account

router = APIRouter(prefix="/api/resident/requests")


class DraftPayload(BaseModel):
    location: str
    description: str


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


class HistoryEntry(BaseModel):
    created_at: datetime
    actor: str
    previous_status: RequestStatus | None
    new_status: RequestStatus
    comment: str | None


class RequestDetail(RequestSummary):
    location: str
    map_address: str | None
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
        text_revision=item.text_revision,
        description=item.description,
        created_at=as_utc(item.created_at),
        executor=ExecutorInfo.model_validate(item.executor, from_attributes=True)
        if item.executor
        else None,
        attachments=[
            AttachmentInfo(id=file.id, filename=file.filename)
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
        request_id = drafts.create_draft(
            db, user, drafts.DraftInput(payload.location, payload.description)
        )
    except InvalidInput as exc:
        raise HTTPException(422, detail=exc.errors) from exc
    return build_detail(db, get_request(db, user, request_id))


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
    data = replace(
        drafts.DraftInput.from_draft(draft),
        location=payload.location,
        description=payload.description,
    )
    try:
        drafts.edit_draft(db, user, request_id, data, payload.text_revision)
    except InvalidInput as exc:
        raise HTTPException(422, detail=exc.errors) from exc
    return build_detail(db, get_request(db, user, request_id))

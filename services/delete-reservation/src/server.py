import logging
import os
from concurrent import futures
from pathlib import Path

import grpc
import psycopg

import delete_reservation_pb2
import delete_reservation_pb2_grpc
from main import delete_reservation


class DeleteReservationService(delete_reservation_pb2_grpc.DeleteReservationServiceServicer):
    def __init__(self, database_url: str):
        self.database_url = database_url

    def DeleteReservation(self, request, context):
        try:
            deleted = delete_reservation(request.reservation_id, self.database_url)
        except ValueError as error:
            context.abort(grpc.StatusCode.INVALID_ARGUMENT, str(error))
        except psycopg.Error:
            logging.exception("Database error while deleting a reservation.")
            context.abort(grpc.StatusCode.INTERNAL, "Database error while deleting the reservation.")

        if not deleted:
            context.abort(grpc.StatusCode.NOT_FOUND, "Reservation was not found.")

        return delete_reservation_pb2.DeleteReservationResponse(deleted=True)


def serve() -> None:
    database_url = os.environ["DATABASE_URL"]
    grpc_port = os.environ.get("GRPC_PORT", "50051")
    schema = Path(__file__).resolve().parents[1] / "schema.sql"
    with psycopg.connect(database_url) as connection:
        connection.execute(schema.read_text(encoding="utf-8"))

    server = grpc.server(futures.ThreadPoolExecutor(max_workers=10))
    delete_reservation_pb2_grpc.add_DeleteReservationServiceServicer_to_server(
        DeleteReservationService(database_url), server
    )
    port = server.add_insecure_port(f"[::]:{grpc_port}")
    server.start()
    logging.info("Delete Reservation service listening on port %s.", port)
    server.wait_for_termination()


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO)
    serve()

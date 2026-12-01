import argparse
import os
import sys

import psycopg


def delete_reservation(reservation_id: str, database_url: str) -> bool:
    if not reservation_id.strip():
        raise ValueError("Reservation ID must not be blank.")
    if "\0" in reservation_id:
        raise ValueError("Reservation ID must not contain a null character.")

    with psycopg.connect(database_url) as connection:
        deleted_row = connection.execute(
            "DELETE FROM reservations WHERE id = %s RETURNING id",
            (reservation_id,),
        ).fetchone()

    return deleted_row is not None


def main() -> int:
    parser = argparse.ArgumentParser(description="Delete a reservation by ID.")
    parser.add_argument("reservation_id", help="ID of the reservation to delete")
    args = parser.parse_args()

    database_url = os.environ.get("DATABASE_URL")
    if not database_url:
        parser.error("DATABASE_URL must be set.")

    try:
        deleted = delete_reservation(args.reservation_id, database_url)
    except ValueError as error:
        parser.error(str(error))
    except psycopg.Error:
        print("Database error while deleting the reservation.", file=sys.stderr)
        return 1

    if not deleted:
        print(f"Reservation {args.reservation_id} was not found.", file=sys.stderr)
        return 1

    print(f"Deleted reservation {args.reservation_id}.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

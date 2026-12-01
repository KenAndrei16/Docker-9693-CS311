FROM python:3.12-slim

WORKDIR /app
COPY services/delete-reservation/requirements.txt .
RUN python -m pip install --no-cache-dir -r requirements.txt
COPY services/delete-reservation/schema.sql .
COPY services/delete-reservation/src/ ./src/
COPY proto/delete_reservation.proto ./proto/
RUN python -m grpc_tools.protoc -I proto --python_out=src --grpc_python_out=src proto/delete_reservation.proto
CMD ["python", "src/server.py"]

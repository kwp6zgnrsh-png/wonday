FROM python:3.12-slim
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 WORKER_STATE_PATH=/state/responses.sqlite3
WORKDIR /srv
COPY worker/requirements.txt /srv/worker/requirements.txt
RUN pip install --no-cache-dir numpy==2.2.6 -r worker/requirements.txt \
    && useradd --uid 10001 --create-home worker \
    && mkdir /state && chown worker:worker /state
COPY worker/app /srv/worker/app
COPY worker/code/pipeline/run_weather_pipeline.py /srv/worker/code/pipeline/run_weather_pipeline.py
COPY worker/code/step03/weather_component_scores.py /srv/worker/code/step03/weather_component_scores.py
COPY worker/code/step04/prior_rain_reconstruction.py /srv/worker/code/step04/prior_rain_reconstruction.py
COPY worker/code/step05/weights.json /srv/worker/code/step05/weights.json
COPY worker/code/step06/payout_rules.py worker/code/step06/shared_payout_rules.json worker/code/step06/reason_selected_policy.json /srv/worker/code/step06/
COPY worker/code/step07/common.py worker/code/step07/score_ecod_weather.py worker/code/step07/ecod_inference.py /srv/worker/code/step07/
COPY worker/code/step07/reference/ai1_ecod_reference.npz worker/code/step07/reference/ai2_ecod_reference.npz worker/code/step07/reference/ecod_model_manifest.json worker/code/step07/reference/ecod_rain_calibrations.json /srv/worker/code/step07/reference/
USER worker
CMD ["python", "-m", "worker.app"]

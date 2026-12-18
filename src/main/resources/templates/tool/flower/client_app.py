"""{tool.className}: a Flower ClientApp - trains/evaluates on this site's own local data."""
import numpy as np
from flwr.app import ArrayRecord, Context, Message, MetricRecord, RecordDict
from flwr.clientapp import ClientApp

app = ClientApp()


@app.train()
def train(msg: Message, context: Context) -> Message:
    # TODO replace with your real local training logic. Read this site's data with
    # task.input_path("<input name from app.yml>"), e.g. pandas.read_csv(input_path("input")):
    # FL-Net stages the clinic's approved data there before the container starts. Never send the
    # raw data itself back, only derived results (weights, metrics).
    ndarrays = msg.content["arrays"].to_numpy_ndarrays()
    model = [layer + np.random.rand(*layer.shape) for layer in ndarrays]

    content = RecordDict(\{
        "arrays": ArrayRecord(model),
        "metrics": MetricRecord(\{"num-examples": 1\}),
    \})
    return Message(content=content, reply_to=msg)


@app.evaluate()
def evaluate(msg: Message, context: Context) -> Message:
    # TODO replace with your real local evaluation logic
    content = RecordDict(\{"metrics": MetricRecord(\{"num-examples": 1\})\})
    return Message(content=content, reply_to=msg)

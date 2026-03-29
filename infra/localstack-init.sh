#!/bin/bash
echo "Initializing LocalStack..."

awslocal s3 mb s3://streaming-videos --region ap-northeast-2
awslocal s3 mb s3://streaming-hls --region ap-northeast-2

awslocal sqs create-queue --queue-name transcode-queue --region ap-northeast-2
awslocal sqs create-queue --queue-name transcode-dlq --region ap-northeast-2

echo "LocalStack initialization complete."

#!/bin/sh
set -eu

sh mqadmin updateTopic -n namesrv:9876 -c DefaultCluster -t mall_probe_normal -a +message.type=NORMAL
sh mqadmin updateTopic -n namesrv:9876 -c DefaultCluster -t mall_probe_delay -a +message.type=DELAY
sh mqadmin updateTopic -n namesrv:9876 -c DefaultCluster -t mall_order_expiry_delay -a +message.type=DELAY
sh mqadmin updateTopic -n namesrv:9876 -c DefaultCluster -t mall_trade_events -a +message.type=NORMAL
sh mqadmin updateSubGroup -n namesrv:9876 -c DefaultCluster -g mall_probe_normal_group
sh mqadmin updateSubGroup -n namesrv:9876 -c DefaultCluster -g mall_probe_delay_group
sh mqadmin updateSubGroup -n namesrv:9876 -c DefaultCluster -g mall_order_expiry_delay_group
sh mqadmin updateSubGroup -n namesrv:9876 -c DefaultCluster -g mall_points_group
sh mqadmin updateSubGroup -n namesrv:9876 -c DefaultCluster -g mall_notification_group

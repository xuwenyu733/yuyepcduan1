package cn.iocoder.yudao.module.fish.controller.admin.daping.fishbatch;

import cn.iocoder.yudao.framework.common.util.easy.EasyBigDecimalUtil;
import cn.iocoder.yudao.framework.common.util.easy.EasyDateUtil;
import cn.iocoder.yudao.framework.common.util.easy.EasyListUtil;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseInItemDO;
import cn.iocoder.yudao.module.fish.controller.admin.daping.fishbatch.po.TransferPo;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.to.PondFishDetailAddTypeEnum;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkfishoperationlog.ZkFishOperationLogDO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpond.ZkPondDO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpondfishdetail.ZkPondFishDetailDO;
import cn.iocoder.yudao.module.fish.dal.mysql.daping.DaPingMapper;
import cn.iocoder.yudao.module.fish.service.zkpond.ZkPondService;
import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

/**
 * @创建人 lr
 * @创建时间 2025-09-19
 * @描述
 */
@Component
public class FishDetail2Node {
    @Resource
    private DaPingMapper daPingMapper;
    @Resource
    private ZkPondService zkPondService;
    @Resource
    private FishInfoTool fishInfoTool;
    @Resource
    private SplitForIn splitForIn;

    // 存量由池主档提供，只能按池累计一次。混批池没有可据以拆分的实时分批尾数。
    private record StockSource(FishNode.SourceKind kind, List<String> batches) {
        static StockSource resolve(List<ZkPondFishDetailDO> inputs, Map<String, ErpPurchaseInItemDO> purchases) {
            Set<String> batches = new TreeSet<>();
            for (ZkPondFishDetailDO input : inputs) {
                String number = input.getBatchNumber();
                ErpPurchaseInItemDO purchase = purchases.get(number);
                if (purchase == null || (StringUtils.isNotBlank(input.getProductNo())
                        && !"0".equals(input.getProductNo()) && StringUtils.isNotBlank(purchase.getProductNo())
                        && !input.getProductNo().equals(purchase.getProductNo()))) {
                    return new StockSource(FishNode.SourceKind.PENDING, List.of());
                }
                batches.add(number);
            }
            return new StockSource(batches.size() > 1 ? FishNode.SourceKind.MIXED : FishNode.SourceKind.PURCHASE,
                    List.copyOf(batches));
        }
    }

    public List<FishTree> buildStockTrees(List<ZkPondFishDetailDO> movements, List<ErpPurchaseInItemDO> purchases) {
        Map<String, ErpPurchaseInItemDO> byBatch = new HashMap<>();
        for (ErpPurchaseInItemDO purchase : purchases) {
            byBatch.put(purchase.getRelationOrderNo(), purchase);
        }
        Map<Long, List<ZkPondFishDetailDO>> inputs = new LinkedHashMap<>();
        Map<Long, List<ZkPondFishDetailDO>> adjustments = new HashMap<>();
        List<ZkPondFishDetailDO> splits = new ArrayList<>();
        for (ZkPondFishDetailDO d : movements) {
            if (PondFishDetailAddTypeEnum.ADD.getAddType().equals(d.getAddType())) {
                inputs.computeIfAbsent(d.getPondId(), key -> new ArrayList<>()).add(d);
            } else if (PondFishDetailAddTypeEnum.ADJUST_UP.getAddType().equals(d.getAddType())) {
                adjustments.computeIfAbsent(d.getPondId(), key -> new ArrayList<>()).add(d);
            } else if (PondFishDetailAddTypeEnum.SPLIT.getAddType().equals(d.getAddType())) {
                splits.add(d);
            }
        }
        Map<StockSource, FishTree> groups = new LinkedHashMap<>();
        List<FishNode> nodes = new ArrayList<>();
        for (var entry : inputs.entrySet()) {
            var details = entry.getValue();
            StockSource source = StockSource.resolve(details, byBatch);
            FishTree tree = groups.computeIfAbsent(source, key -> {
                FishNode root;
                if (key.kind() == FishNode.SourceKind.PURCHASE) {
                    ErpPurchaseInItemDO item = byBatch.get(key.batches().get(0));
                    root = new FishNode(item.getRelationOrderNo(), BigDecimal.ZERO, item.getStandard())
                            .build_Purchase(item)
                            .build_fishNodeDetailList(new FishNodeDetail(EasyDateUtil.format(item.getCreateTime(),
                                    "yyyy.MM.dd"), item.getCount().toPlainString(), item.getStandard()));
                } else {
                    // 混批与待核实都是统计分组，不创建虚构的采购批号或入库信息。
                    root = new FishNode().build_fishNodeDetailList(new FishNodeDetail());
                }
                root.setSourceKind(key.kind()).setSourceBatchNumbers(key.batches());
                return new FishTree().addRoot(root);
            });
            FishNode node = detailList2Node(details, "push");
            node.setSourceKind(source.kind()).setSourceBatchNumbers(source.batches());
            if (source.kind() != FishNode.SourceKind.PURCHASE) node.setOriginBatchNumber(null);
            if (source.kind() == FishNode.SourceKind.PENDING) {
                // 盘点调增没有独立入库凭证，单独展示，不能增加投放数量或再次叠加存量。
                for (ZkPondFishDetailDO adj : adjustments.getOrDefault(entry.getKey(), List.of())) {
                    node.getFishNodeDetailList().get(0).build_transferPoList(List.of(new TransferPo()
                            .setTransferTime(EasyDateUtil.format(adj.getCreateTime(), "yyyy-MM-dd HH:mm:ss"))
                            .setTransferFishNum(adj.getFishNum()).setTransferFishSpecText(adj.getFishSpec())
                            .setAddType(adj.getAddType())));
                }
            }
            tree.pushNode(2, node);
            nodes.add(node);
        }
        normalEnhancer4Nodes(nodes);
        List<FishTree> roots = new ArrayList<>(groups.values());
        roots.sort(Comparator.comparing(tree -> tree.getRoot().getSourceKind()));
        roots.forEach(FishTree::flushNodeIndex);
        handleSplitByTrees(3, roots, splits);
        normalEnhancer4TreeNodes(roots, splits);
        return roots;
    }

    /**
     * tree非root节点的指标值往 tree的root节点汇总 统计
     * @param fishTree
     */
    public void sonSum4Root(FishTree fishTree) {
        FishNode root = fishTree.getRoot();
        List<FishNode> fishNodes = fishTree.selectSonNodes();
        if(EasyListUtil.isEmpty(fishNodes)) return;
        root.build_clear();
        BigDecimal feedCount = new BigDecimal(0);
        BigDecimal deadCount = new BigDecimal(0);
        BigDecimal realTimeStoragePool = new BigDecimal(0);
        BigDecimal survivalRate = new BigDecimal(0);
        BigDecimal mortalityRate = new BigDecimal(0);

        BigDecimal dailySpecifications = new BigDecimal(0);
        BigDecimal accumulatedFeedingAmount = new BigDecimal(0);
        BigDecimal accumulativeDeathToll = new BigDecimal(0);
        BigDecimal feedCoefficient = new BigDecimal(0);
        BigDecimal inputCost = new BigDecimal(0);
        BigDecimal biologicalAssets = new BigDecimal(0);
        BigDecimal sumBiologicalAssets = new BigDecimal(0);
        // 后面新增的 信息
        for(FishNode item : fishNodes) {
            feedCount = EasyBigDecimalUtil.add(feedCount, item.getFeedCount());
            deadCount = EasyBigDecimalUtil.add(deadCount, item.getDeadCount());
            realTimeStoragePool = EasyBigDecimalUtil.add(realTimeStoragePool, item.getRealTimeStoragePool());
            // survivalRate = EasyBigDecimalUtil.add(survivalRate, item.getSurvivalRate());
            mortalityRate = EasyBigDecimalUtil.add(mortalityRate, item.getMortalityRate());
            FishNodeDetail fishNodeDetail = item.getFishNodeDetailList().get(0);

            dailySpecifications = EasyBigDecimalUtil.add(dailySpecifications,  fishNodeDetail.getDailySpecifications());
            accumulatedFeedingAmount = EasyBigDecimalUtil.add(accumulatedFeedingAmount,  EasyBigDecimalUtil.toNumber(fishNodeDetail.getAccumulatedFeedingAmount()+""));
            accumulativeDeathToll = EasyBigDecimalUtil.add(accumulativeDeathToll,  EasyBigDecimalUtil.toNumber(fishNodeDetail.getAccumulativeDeathToll()+""));
            feedCoefficient = EasyBigDecimalUtil.add(feedCoefficient, fishNodeDetail.getFeedCoefficient());
            inputCost = EasyBigDecimalUtil.add(inputCost, item.getInputCost());
            biologicalAssets = EasyBigDecimalUtil.add(biologicalAssets, item.getBiologicalAssets());
            sumBiologicalAssets = EasyBigDecimalUtil.add(sumBiologicalAssets, fishNodeDetail.getSumBiologicalAssets());
            root.build_sevenDayMortalityRate3(item.getSevenDayMortalityRate(), realTimeStoragePool)
                    .build_inputCost(item.getInputCost()).build_realTimeStoragePool(item.getRealTimeStoragePool())
                    .build_accumulativeDeathToll(item.getAccumulativeDeathToll(), item.getMortalityRate())
                    .build_accumulatedFeedingAmount(item.getAccumulatedFeedingAmount(), item.getAccumulatedWeightGain())
                    .build_saleFishNum(item.getSaleFishNum(), item.getSaleWeight(), item.getAvgFishSpec())
                    .build_biologicalAssets(item.getBiologicalAssets(), item.getSumBiologicalAssets(), item.getAvgBaitCoefficient())
                    ;
        }
        mortalityRate = EasyBigDecimalUtil.divide(accumulativeDeathToll, EasyBigDecimalUtil.add(realTimeStoragePool, accumulativeDeathToll));
        survivalRate = EasyBigDecimalUtil.subtract(new BigDecimal(1), mortalityRate);
        dailySpecifications = EasyBigDecimalUtil.divide(dailySpecifications, new BigDecimal(fishNodes.size()));
        feedCoefficient = EasyBigDecimalUtil.divide(feedCoefficient,
                new BigDecimal(fishNodes.stream().filter(obj -> EasyBigDecimalUtil.gt0(obj.getFishNodeDetailList().get(0).getFeedCoefficient())).toList().size()));
        // inputCost = EasyBigDecimalUtil.divide(inputCost, new BigDecimal(fishNodes.size()));
        // biologicalAssets = EasyBigDecimalUtil.divide(biologicalAssets, new BigDecimal(fishNodes.size()));

        root.build_rate_feed_dead(survivalRate, feedCount, deadCount).setMortalityRate(mortalityRate).build_avgRes(fishNodes.size());
        root.getFishNodeDetailList().get(0).build_accumulate(dailySpecifications+"", accumulatedFeedingAmount+"", accumulativeDeathToll+"",
                feedCoefficient+"", inputCost+"", biologicalAssets+"")
                .setSumBiologicalAssets(sumBiologicalAssets);
    }

    /**
     * 1.节点信息汇总，son node向root汇总
     * 2. 所有节点的 转入信息补充
     * @param fishTreeList
     */
    public void normalEnhancer4TreeNodes(List<FishTree> fishTreeList, List<ZkPondFishDetailDO> splits) {
        if(EasyListUtil.isEmpty(fishTreeList)) return;
        // 0. 所有节点需要添加 转入：分池类型
        splitForIn.splitForInExe(fishTreeList, splits);
        for(FishTree fishTree : fishTreeList) {
            // 1. 计算 分池节点 统计数据
            normalEnhancer4Other(fishTree);
            // System.out.println(String.format("normalEnhancer4TreeNodes 10==================>fishTree:%s", JSON.toJSONString(fishTree)));
            // 2. 子节点数据汇总到父节点
            sonSum4Root(fishTree);
            // System.out.println(String.format("normalEnhancer4TreeNodes 11==================>fishTree:%s", JSON.toJSONString(fishTree)));
            fishTree.flushNodeIndex();
        }
    }
    /**
     * 计算 分池节点 统计数据
     * @param fishTree
     */
    public void normalEnhancer4Other(FishTree fishTree) {
        // 1. 鱼树 2级 统计指标 补充
        List<String> whiteSplit = Arrays.asList("1", "2");
        Map<String, List<FishNode>> treeMap = fishTree.getTreeMap();
        for(String level : treeMap.keySet()) {
            if(whiteSplit.contains(level)) continue;
            List<FishNode> fishNodes = treeMap.get(level);
            normalEnhancer4Nodes(fishNodes);
        }
    }
    /**
     * 鱼树 2级 统计指标 补充
     * @param fishNodes
     */
    public void normalEnhancer4Nodes(List<FishNode> fishNodes) {
        if(EasyListUtil.isEmpty(fishNodes)) return;
        Set<Long> pondIds = fishNodes.stream().map(FishNode::getPondId).collect(Collectors.toSet());
        Map<Long, ZkPondDO> ponds = zkPondService.getZkPondList(pondIds).stream()
                .collect(Collectors.toMap(ZkPondDO::getId, pond -> pond));
        Map<Long, ZkFishOperationLogDO> logs = daPingMapper
                .selectLatestStockLogs(TenantContextHolder.getRequiredTenantId(), pondIds).stream()
                .collect(Collectors.toMap(ZkFishOperationLogDO::getPondId, log -> log));
        for (FishNode node : fishNodes) {
            ZkPondDO pond = ponds.get(node.getPondId());
            ZkFishOperationLogDO latest = logs.get(node.getPondId());
            if (pond != null) node.build_pondBase(pond);
            if (latest != null) node.build_operationLog(latest);
            // 首次打开时统计任务可能尚未执行。实时存量使用主档，不能显示原投放尾数。
            if (pond != null && pond.getFishNum() != null) {
                node.setRealTimeStoragePool(BigDecimal.valueOf(pond.getFishNum()));
                if (latest == null) {
                    if (EasyBigDecimalUtil.gt0(pond.getFishSpec())) {
                        node.setFishSpec(pond.getFishSpec().toPlainString());
                    }
                    node.setBiologicalAssets(pond.getTotalWeight());
                    node.setSumBiologicalAssets(pond.getTotalWeight());
                }
            }
        }
    }

    /**
     * 当前值和历史值进行比对
     * @param historyRoots
     * @param currRoots
     */
    public void handleUpOrDown(List<FishTree> historyRoots, List<FishTree> currRoots) {
        for(FishTree currTree : currRoots) {
            if (currTree.getRoot().getSourceKind() != FishNode.SourceKind.PURCHASE) continue;
            // 1. 找到历史 树
            FishTree historyTree = null;
            for(FishTree historyItem : historyRoots) {
                if(StringUtils.equals(currTree.getRoot().getOriginBatchNumber(), historyItem.getRoot().getOriginBatchNumber())) {
                    historyTree = historyItem;
                    break;
                }
            }
            if(historyTree == null) continue;
            // 2. 指标 对比
            exe_handleUpOrDown(historyTree, currTree);
        }
    }
    public FishTree exe_handleUpOrDown(FishTree historyTree, FishTree currTree) {
        Map<String, List<FishNode>> history_treeMap = historyTree.getTreeMap();
        Map<String, List<FishNode>> curr_treeMap = currTree.getTreeMap();
        for(String level : curr_treeMap.keySet()) {
            List<FishNode> currNodes = curr_treeMap.get(level);
            List<FishNode> historyNodes = history_treeMap.get(level);

            exe_handleUpOrDown4Nodes(historyNodes, currNodes);
        }
        return currTree;
    }
    public List<FishNode> exe_handleUpOrDown4Nodes(List<FishNode> historyNodes, List<FishNode> currNodes) {
        if(EasyListUtil.isEmpty(historyNodes)) return currNodes;
        if(EasyListUtil.isEmpty(currNodes)) return currNodes;
        for(FishNode curr : currNodes) {
            // 1. 找到历史
            FishNode history = null;
            for(FishNode historyItem : historyNodes) {
                if(historyItem != null && curr != null && Objects.equals(1, curr.getNodeType()) && curr.getOriginBatchNumber() != null
                        && historyItem.getOriginBatchNumber() != null
                        && StringUtils.equals(curr.getOriginBatchNumber(), historyItem.getOriginBatchNumber())) {
                    history = historyItem;
                    break;
                }
                if(historyItem != null && curr != null && Objects.equals(2, curr.getNodeType())  && curr.getPondId() != null
                        && historyItem.getPondId() != null
                        && Objects.equals(curr.getPondId(), historyItem.getPondId())) {
                    history = historyItem;
                    break;
                }
            }
            if(history == null) continue;
            // 2. 处理历史
            BigDecimal subtractFeedCount = EasyBigDecimalUtil.subtract(curr.getFeedCount(), history.getFeedCount());
            subtractFeedCount = EasyBigDecimalUtil.toScale(subtractFeedCount, 2);
            BigDecimal subtractDeadCount = EasyBigDecimalUtil.subtract(curr.getDeadCount(), history.getDeadCount());
            subtractDeadCount = EasyBigDecimalUtil.toScale(subtractDeadCount, 2);
            String feedCountTrend = "down";
            String deadCountTrend = "down";
            if(EasyBigDecimalUtil.gt0(subtractFeedCount)) {
                feedCountTrend = "up";
            } else if(EasyBigDecimalUtil.ge0(subtractFeedCount)) {
                feedCountTrend = "flat";
            }
            if(EasyBigDecimalUtil.gt0(subtractDeadCount)) {
                deadCountTrend = "up";
            } else if(EasyBigDecimalUtil.ge0(subtractDeadCount)) {
                deadCountTrend = "flat";
            }
            curr.build_upOrDown(subtractFeedCount+"", feedCountTrend, subtractDeadCount+"", deadCountTrend);
            // System.out.println("curr=====================>"+ JSON.toJSONString(curr));
        }
        return currNodes;
    }

    public void handleSplitByTrees(Integer level, List<FishTree> roots, List<ZkPondFishDetailDO> splits) {
        if (EasyListUtil.isEmpty(roots) || EasyListUtil.isEmpty(splits)) return;
        // 同一分池目标也可能已有直接投放，不能在两个采购批次下重复计入整池存量。
        Set<Long> assigned = roots.stream().flatMap(tree -> tree.getPondIdSet().stream()).collect(Collectors.toSet());
        for (FishTree fishTree : roots) {
            // 每层只扩展尚未显示的目标池，沿用原有的最大分池深度。
            for (int depth = 0; depth < 6; depth++) {
                if (!addSplitLevel(level + depth, fishTree, splits, assigned)) break;
                assigned.addAll(fishTree.getPondIdSet());
            }
        }
    }

    private boolean addSplitLevel(int level, FishTree fishTree, List<ZkPondFishDetailDO> splits, Set<Long> assigned) {
        List<FishNode> fishNodes = fishTree.selectSonNodes();
        Set<Long> parentPondIds = fishTree.getPondIdSet();
        List<ZkPondFishDetailDO> fishDetailList = splits.stream()
                .filter(d -> parentPondIds.contains(d.getPondId()) && !assigned.contains(d.getTargetPondId()))
                .toList();
        if (fishDetailList.isEmpty()) return false;
        // 2. 分池级别 统计
        List<FishNode> list = new ArrayList<>();
        // 按照 分塘 进行分组
        Map<Long, List<ZkPondFishDetailDO>> originPondId2Details = fishDetailList.stream().collect(Collectors.groupingBy(ZkPondFishDetailDO::getTargetPondId));
        for(Long targetPondId : originPondId2Details.keySet()) {
            List<ZkPondFishDetailDO> tempList = originPondId2Details.get(targetPondId);
            if(EasyListUtil.isEmpty(tempList)) continue;

            FishNode fishNode = detailList2Node(tempList, "split");
            if(fishNode != null) list.add(fishNode.build_parentNode(ParentNodeItem.selectByTreeAndSplitList(fishNodes, tempList)));
        }
        fishTree.pushNodes(level, list).flushNodeIndex();
        // 3. tree父级节点填充 detail信息
        fishInfoTool.enhancerTree2(fishNodes, fishDetailList);
        return !list.isEmpty();
    }
    public FishNode getNodeByPondId(List<FishNode> fishNodes, Long currPondId) {
        for(FishNode item : fishNodes) {
            if(Objects.equals(currPondId, item.getPondId())) return item;
        }
        return null;
    }

    /**
     * 鱼操作明细列表 2 树node列表
     * @param tempList
     * @param type split:分池;push:投放;
     * @return
     */
    public FishNode detailList2Node(List<ZkPondFishDetailDO> tempList, String type) {
        if(EasyListUtil.isEmpty(tempList)) return null;
        // 2. 分池级别 统计
        FishNode fishNode = null;
        FishNodeDetail fishNodeDetail = null;
        for(ZkPondFishDetailDO item : tempList) {
            // 1. 创建 节点
            if(fishNode == null) {
                if(StringUtils.equals("push", type)) {
                    fishNode = new FishNode(item.getBatchNumber(), item.getWorkshopId(), item.getWorkshopName(), null, item.getPondSystemName(),
                            item.getPondNum(), item.getPondId(), item.getPondName(), item.getPondDetailNum(), new BigDecimal(item.getFishNum()), item.getFishSpec());
                } else if(StringUtils.equals("split", type)) {
                    fishNode = new FishNode(item.getBatchNumber(), null, null, null, item.getTargetPondSystemName(),
                            item.getTargetPondNum(), item.getTargetPondId(), item.getTargetPondName(), item.getTargetPondDetailNum(), new BigDecimal(item.getFishNum()), item.getTargetFishSpec());
                }
            } else {
                if(StringUtils.equals("push", type)) {
                    fishNode.build_fishBase(new BigDecimal(item.getFishNum()), item.getFishSpec());
                } else if(StringUtils.equals("split", type)) {
                    fishNode.build_fishBase(new BigDecimal(item.getFishNum()), item.getTargetFishSpec());
                }
            }
            // 2. 创建 节点明细
            if(fishNodeDetail == null) {
                fishNodeDetail = new FishNodeDetail(EasyDateUtil.format(item.getCreateTime(), "yyyy.MM.dd"), item.getFishNum()+"", fishNode.getFishSpec(), item.getSplitRadio()+"");
            } else {
                fishNodeDetail.build_fishBase(EasyDateUtil.format(item.getCreateTime(), "yyyy.MM.dd"), fishNode.getRealTimeStoragePool()+"", fishNode.getFishSpec(), item.getSplitRadio()+"");
            }
            // 3. 创建 节点明细 转入push，split不需要，会在后面汇总 统计
            if(StringUtils.equals("push", type)) {
                BigDecimal transferSevenDayMortalityRatePer = item.getSevenDayMortalityRate() == null ? null
                        : EasyBigDecimalUtil.divide(BigDecimal.valueOf(item.getSevenDayMortalityRate()), BigDecimal.valueOf(item.getFishNum()));
                TransferPo transferPo = new TransferPo(EasyDateUtil.format(item.getCreateTime(), "yyyy-MM-dd HH:mm:ss"),
                        item.getFishNum(), item.getTargetWeight(), EasyBigDecimalUtil.toNumber(item.getFishSpec()), item.getSplitRadio(), item.getSevenDayMortalityRate(), transferSevenDayMortalityRatePer,
                        PondFishDetailAddTypeEnum.ADD.getAddType(), null)
                        .setTransferFishSpecText(item.getFishSpec())
                        .setBatchNumber(item.getBatchNumber());
                fishNodeDetail.build_transferPoList(List.of(transferPo));
            }
        }
        // System.out.println(String.format("detailList2Node 8==================>fishNode:%s", JSON.toJSONString(fishNode)));
        return fishNode.build_fishNodeDetailList(fishNodeDetail);
    }


    /**
     * 书节点里面的空数据 realTimeStoragePool 删除
     * @param fishTreeList
     */
    public List<FishTree> treeNodesRemoveEmpty(List<FishTree> fishTreeList) {
        if(EasyListUtil.isEmpty(fishTreeList)) return fishTreeList;
        // 0. 所有树需要遍历
        for(FishTree fishTree : fishTreeList) {
            // 1. 去掉树的空node
            fishTree.emptyNodesRemove();
        }
        return fishTreeList.stream().filter(tree -> !tree.selectSonNodes().isEmpty()).toList();
    }


}

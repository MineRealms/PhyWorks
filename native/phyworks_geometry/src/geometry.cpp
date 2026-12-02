#include "geometry.hpp"
#include <algorithm>
#include <cmath>
#include <limits>
#include <numeric>
#include <stdexcept>

namespace phyworks {
namespace {
constexpr double epsilon = 1e-7;
Vec3 sub(Vec3 a, Vec3 b) { return {a.x-b.x,a.y-b.y,a.z-b.z}; }
Vec3 cross(Vec3 a, Vec3 b) { return {a.y*b.z-a.z*b.y,a.z*b.x-a.x*b.z,a.x*b.y-a.y*b.x}; }
double dot(Vec3 a, Vec3 b) { return a.x*b.x+a.y*b.y+a.z*b.z; }
double axis(Vec3 a, int i) { return i==0?a.x:i==1?a.y:a.z; }
Bounds combine(Bounds a, Bounds b) {
    return {{std::min(a.min.x,b.min.x),std::min(a.min.y,b.min.y),std::min(a.min.z,b.min.z)},
            {std::max(a.max.x,b.max.x),std::max(a.max.y,b.max.y),std::max(a.max.z,b.max.z)}};
}
bool interval(const Bounds& bounds, const Ray& ray, double& low, double& high) {
    low=0;high=ray.limit;
    for(int i=0;i<3;++i) {
        double origin=axis(ray.start,i),dir=axis(ray.direction,i),min=axis(bounds.min,i),max=axis(bounds.max,i);
        if(std::abs(dir)<1e-12) { if(origin<min-epsilon||origin>max+epsilon)return false; }
        else {
            double a=(min-origin)/dir,b=(max-origin)/dir;
            if(a>b)std::swap(a,b);
            low=std::max(low,a);high=std::min(high,b);
            if(low>high+epsilon)return false;
        }
    }
    return high>=0;
}
bool finite(Vec3 v) { return std::isfinite(v.x)&&std::isfinite(v.y)&&std::isfinite(v.z); }
}

Geometry Geometry::mesh(std::vector<float> vertices, std::vector<int32_t> indices) {
    if(vertices.size()<9||vertices.size()%3||vertices.size()>6000000||indices.empty()||indices.size()%3||indices.size()>6000000)
        throw std::invalid_argument("Invalid or oversized triangle mesh");
    for(float value:vertices)if(!std::isfinite(value)||std::abs(value)>1000000)throw std::invalid_argument("Invalid mesh coordinate");
    for(int32_t index:indices)if(index<0||static_cast<size_t>(index)>=vertices.size()/3)throw std::invalid_argument("Invalid mesh index");
    Geometry result;result.vertices_=std::move(vertices);result.indices_=std::move(indices);
    for(size_t i=0;i<result.indices_.size();i+=3) {
        Bounds bounds{{1e30,1e30,1e30},{-1e30,-1e30,-1e30}};
        for(int j=0;j<3;++j) {
            size_t p=static_cast<size_t>(result.indices_[i+j])*3;
            Vec3 v{result.vertices_[p],result.vertices_[p+1],result.vertices_[p+2]};
            bounds=combine(bounds,{v,v});
        }
        result.bounds_.push_back(bounds);
    }
    result.order_.resize(result.bounds_.size());std::iota(result.order_.begin(),result.order_.end(),0);
    result.build(0,static_cast<uint32_t>(result.order_.size()));return result;
}

Geometry Geometry::boxes(std::vector<float> values) {
    if(values.empty()||values.size()%6||values.size()>4096*6)throw std::invalid_argument("Invalid box compound");
    Geometry result;result.boxes_=true;
    for(size_t i=0;i<values.size();i+=6) {
        Bounds bounds{{values[i],values[i+1],values[i+2]},{values[i+3],values[i+4],values[i+5]}};
        if(!finite(bounds.min)||!finite(bounds.max))throw std::invalid_argument("Invalid box coordinate");
        for(int j=0;j<3;++j)if(axis(bounds.min,j)>=axis(bounds.max,j)||std::abs(axis(bounds.min,j))>1000000||std::abs(axis(bounds.max,j))>1000000)
            throw std::invalid_argument("Invalid box bounds");
        result.bounds_.push_back(bounds);
    }
    result.order_.resize(result.bounds_.size());std::iota(result.order_.begin(),result.order_.end(),0);
    result.build(0,static_cast<uint32_t>(result.order_.size()));return result;
}

uint32_t Geometry::build(uint32_t begin,uint32_t count) {
    uint32_t index=static_cast<uint32_t>(nodes_.size());
    Bounds bounds=bounds_[order_[begin]];
    for(uint32_t i=begin+1;i<begin+count;++i)bounds=combine(bounds,bounds_[order_[i]]);
    nodes_.push_back({bounds,begin,count,0,0});
    if(count<=8)return index;
    Vec3 extent=sub(bounds.max,bounds.min);int split=extent.x>extent.y?0:1;if(axis(extent,split)<extent.z)split=2;
    uint32_t middle=begin+count/2;
    std::nth_element(order_.begin()+begin,order_.begin()+middle,order_.begin()+begin+count,[&](uint32_t a,uint32_t b){
        return axis(bounds_[a].min,split)+axis(bounds_[a].max,split)<axis(bounds_[b].min,split)+axis(bounds_[b].max,split);
    });
    uint32_t left=build(begin,middle-begin),right=build(middle,begin+count-middle);
    nodes_[index]={bounds,begin,0,left,right};return index;
}

double Geometry::mesh_exit(uint32_t nodeIndex,const Ray& ray,double best) const {
    const Node& node=nodes_[nodeIndex];double low,high;
    if(!interval(node.bounds,ray,low,high)||low>best)return best;
    if(!node.count)return mesh_exit(node.right,ray,mesh_exit(node.left,ray,best));
    for(uint32_t i=node.begin;i<node.begin+node.count;++i) {
        size_t triangle=static_cast<size_t>(order_[i])*3;
        auto vertex=[&](int j){size_t p=static_cast<size_t>(indices_[triangle+j])*3;return Vec3{vertices_[p],vertices_[p+1],vertices_[p+2]};};
        Vec3 a=vertex(0),e1=sub(vertex(1),a),e2=sub(vertex(2),a);
        Vec3 normal=cross(e1,e2);
        if(dot(normal,ray.direction)<=1e-14)continue;
        Vec3 p=cross(ray.direction,e2);double determinant=dot(e1,p);
        if(std::abs(determinant)<1e-14)continue;
        Vec3 t=sub(ray.start,a);double u=dot(t,p)/determinant;
        if(u<-epsilon||u>1+epsilon)continue;
        Vec3 q=cross(t,e1);double v=dot(ray.direction,q)/determinant;
        if(v<-epsilon||u+v>1+epsilon)continue;
        double distance=dot(e2,q)/determinant;
        if(distance>epsilon&&distance<=ray.limit&&distance<best)best=distance;
    }
    return best;
}

void Geometry::box_intervals(uint32_t nodeIndex,const Ray& ray,std::vector<std::array<double,2>>& intervals) const {
    const Node& node=nodes_[nodeIndex];double low,high;
    if(!interval(node.bounds,ray,low,high))return;
    if(!node.count) {box_intervals(node.left,ray,intervals);box_intervals(node.right,ray,intervals);return;}
    for(uint32_t i=node.begin;i<node.begin+node.count;++i)
        if(interval(bounds_[order_[i]],ray,low,high))intervals.push_back({low,high});
}

double Geometry::exit_distance(const Ray& ray) const {
    if(!finite(ray.start)||!finite(ray.direction)||!std::isfinite(ray.limit)||ray.limit<=0||ray.limit>64||std::abs(dot(ray.direction,ray.direction)-1)>1e-5)
        throw std::invalid_argument("Invalid thickness ray");
    if(!boxes_)return mesh_exit(0,ray,std::numeric_limits<double>::infinity());
    std::vector<std::array<double,2>> intervals;intervals.reserve(32);box_intervals(0,ray,intervals);
    std::sort(intervals.begin(),intervals.end());
    if(intervals.empty()||intervals[0][0]>epsilon)return std::numeric_limits<double>::infinity();
    double end=intervals[0][1];
    for(size_t i=1;i<intervals.size()&&intervals[i][0]<=end+epsilon;++i)end=std::max(end,intervals[i][1]);
    return end<ray.limit-epsilon&&end>epsilon?end:std::numeric_limits<double>::infinity();
}
}
